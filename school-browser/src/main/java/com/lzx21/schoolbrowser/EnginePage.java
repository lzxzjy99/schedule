package com.lzx21.schoolbrowser;
import android.view.View;
import org.json.JSONObject;
public interface EnginePage {
    interface Policy { boolean accepts(String url); }
    interface Reply { void receive(String result); }
    interface Listener { void changed(); void failed(); }
    View getView(); String getUrl(); long getGeneration(); boolean isLoading(); boolean isBridgeReady();
    boolean canGoBack(); void goBack(); void reload(); void navigate(String target); void setActive(boolean active);
    default void setHeadless(boolean headless) {}
    void start(String target); void request(JSONObject command, Reply reply); void close();
}
