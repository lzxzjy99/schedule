package com.lzx21.schoolbrowser;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONObject;
import org.mozilla.geckoview.*;

/** Engine-only adapter. No account, timetable policy or database lives in this module. */
public final class EnginePageView extends FrameLayout implements EnginePage {
    private static GeckoRuntime runtime;
    private static GeckoResult<WebExtension> extension;
    private final GeckoView view;
    private final Policy policy;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, Reply> replies = new HashMap<>();
    private GeckoSession session;
    private final java.util.List<GeckoSession> sessions = new java.util.ArrayList<>();
    private WebExtension addon;
    private boolean headless;
    private android.media.ImageReader images;
    private GeckoDisplay display;
    private GeckoSession displayOwner;
    private WebExtension.Port port;
    private String url = "";
    private boolean loading = true, closed = false, back = false, active = true;
    private long generation = 0, next = 0;

    public EnginePageView(Context context, Policy policy, Listener listener) {
        super(context);
        this.policy = policy; this.listener = listener;
        view = new GeckoView(context);
        addView(view, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
    private void trace(String event) {
        if (BuildConfig.DIAGNOSTICS) android.util.Log.i("QingkeBrowser", event + " host=" + android.net.Uri.parse(url).getHost()
            + " generation=" + generation + " loading=" + loading + " bridge=" + (port != null));
    }
    public android.view.View getView() { return this; }
    @Override public void setHeadless(boolean value) { headless = value; }
    public String getUrl() { return url; }
    public long getGeneration() { return generation; }
    public boolean isLoading() { return loading; }
    public boolean isBridgeReady() { return port != null; }
    public boolean canGoBack() { return back; }
    public void goBack() { if (session != null) session.goBack(); }
    public void reload() { if (session != null) session.reload(); }
    public void navigate(String target) {
        if (!closed && session != null && policy.accepts(target)) session.loadUri(target);
    }
    public void setActive(boolean value) { active = value; if (session != null) session.setActive(value); }
    public void start(String target) {
        if (!policy.accepts(target)) { listener.failed(); return; }
        if (runtime == null) {
            runtime = GeckoRuntime.create(getContext().getApplicationContext(), new GeckoRuntimeSettings.Builder()
                .remoteDebuggingEnabled(false).consoleOutput(false).build());
            extension = runtime.getWebExtensionController().ensureBuiltIn(
                "resource://android/assets/qingke-browser/", "school-reader@qingke.local");
        }
        extension.accept(addon -> {
            if (closed) return;
            this.addon = addon; trace("EXTENSION_READY");
            try {
                session = createSession();
                session.open(runtime); attachDisplay(session); session.setActive(active); session.loadUri(target);
            } catch (RuntimeException error) { close(); listener.failed(); }
        }, error -> { if (!closed) { trace("EXTENSION_FAILED"); listener.failed(); } });
    }
    private GeckoSession createSession() {
        GeckoSession created = new GeckoSession();
        sessions.add(created);
        configureSession(created);
        return created;
    }
    private void configureSession(GeckoSession browser) {
            browser.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
                @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
                    if (closed || !(policy.accepts(request.uri) || request.uri.equals("about:blank"))) {
                        if (!closed && s == session) listener.failed();
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    }
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                }
                @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession parent, String target) {
                    if (closed || parent != session || !(policy.accepts(target) || target.equals("about:blank"))) return null;
                    // Return unopened, as required by Gecko. Preserve the actual new-window request,
                    // opener and any form payload instead of replaying its URL as a GET.
                    GeckoSession child = createSession();
                    clearPort(); session = child; generation++; url = target; loading = true;
                    handler.post(() -> {
                        if (closed || session != child) return;
                        try {
                            attachDisplay(child); child.setActive(active); parent.setActive(false); listener.changed();
                        } catch (RuntimeException error) { close(); listener.failed(); }
                    });
                    return GeckoResult.fromValue(child);
                }
                @Override public void onLocationChange(GeckoSession s, String location,
                        java.util.List<GeckoSession.PermissionDelegate.ContentPermission> permissions, Boolean gesture) {
                    if (closed || s != session) return;
                    url = location == null ? "" : location;
                    generation++;
                    trace("LOCATION"); listener.changed();
                }
                @Override public void onCanGoBack(GeckoSession s, boolean value) { if (s == session) back = value; }
                @Override public GeckoResult<String> onLoadError(GeckoSession s, String uri, WebRequestError error) {
                    if (!closed && s == session) { loading = false; listener.failed(); listener.changed(); }
                    return null; // No certificate exceptions or custom error-page redirects.
                }
            });
            browser.setProgressDelegate(new GeckoSession.ProgressDelegate() {
                @Override public void onPageStart(GeckoSession s, String location) {
                    if (closed || s != session) return;
                    loading = true; url = location; generation++;
                    clearPort(); trace("PAGE_START"); listener.changed();
                }
                @Override public void onPageStop(GeckoSession s, boolean success) {
                    if (closed || s != session) return;
                    loading = false;
                    // Redirect cancellation may report false; real failures arrive via onLoadError.
                    trace("PAGE_STOP success=" + success); listener.changed();
                }
            });
            browser.getWebExtensionController().setMessageDelegate(addon, new WebExtension.MessageDelegate() {
                @Override public void onConnect(WebExtension.Port candidate) {
                    if (closed || candidate.sender.session != session || !candidate.sender.isTopLevel()
                            || !policy.accepts(candidate.sender.url)) {
                        trace("PORT_REJECT same_session=" + (candidate.sender.session == session) + " top=" + candidate.sender.isTopLevel());
                        candidate.disconnect(); return;
                    }
                    clearPort(); port = candidate; trace("PORT_CONNECTED");
                    candidate.setDelegate(new WebExtension.PortDelegate() {
                        @Override public void onPortMessage(Object message, WebExtension.Port source) {
                            if (closed || source != port || !(message instanceof JSONObject)) return;
                            JSONObject data = (JSONObject) message;
                            Reply reply = replies.remove(data.optLong("id", -1));
                            if (reply != null) reply.receive(data.optString("result", "null"));
                        }
                        @Override public void onDisconnect(WebExtension.Port source) {
                            if (source == port) { port = null; trace("PORT_DISCONNECTED"); failReplies(); if (!closed) listener.changed(); }
                        }
                    });
                    listener.changed();
                }
            }, "qingke_school");
    }
    private void attachDisplay(GeckoSession page) {
        releaseDisplay();
        if (!headless) { view.setSession(page); return; }
        // Background sessions need a real viewport for semantic-table visibility/layout.
        // Frames are discarded immediately; no screenshots are stored or transmitted.
        // No CPU pixel access is needed. Opaque buffers let Gecko choose RGBX/RGBA
        // without imposing a mismatched ImageReader pixel layout on the producer.
        images = android.media.ImageReader.newInstance(1080, 1920, android.graphics.ImageFormat.PRIVATE, 2);
        images.setOnImageAvailableListener(reader -> {
            if (reader != images) return;
            android.media.Image frame = reader.acquireLatestImage();
            if (frame != null) frame.close();
        }, handler);
        displayOwner = page; display = page.acquireDisplay();
        display.surfaceChanged(new GeckoDisplay.SurfaceInfo.Builder(images.getSurface()).size(1080, 1920).build());
    }
    private void releaseDisplay() {
        view.releaseSession();
        if (display != null) {
            display.surfaceDestroyed(); displayOwner.releaseDisplay(display); display = null; displayOwner = null;
        }
        if (images != null) { images.setOnImageAvailableListener(null, null); images.close(); images = null; }
    }
    public void request(JSONObject command, Reply reply) {
        if (closed || port == null) { reply.receive("null"); return; }
        long id = ++next;
        trace("REQUEST_" + command.optString("op"));
        try { command.put("id", id); replies.put(id, reply); port.postMessage(command); }
        catch (Exception error) { replies.remove(id); reply.receive("null"); }
    }
    private void failReplies() {
        Reply[] pending = replies.values().toArray(new Reply[0]); replies.clear();
        for (Reply reply : pending) reply.receive("null");
    }
    private void clearPort() {
        WebExtension.Port old = port; port = null;
        if (old != null) old.disconnect();
        failReplies();
    }
    public void close() {
        if (closed) return;
        closed = true; handler.removeCallbacksAndMessages(null); clearPort();
        releaseDisplay();
        for (GeckoSession page : sessions) if (page.isOpen()) page.close();
        sessions.clear(); session = null;
    }
}
