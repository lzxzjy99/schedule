"""Check the independent TJU package UI, with an optional anonymous school captcha request."""
from pathlib import Path
import argparse,json,re,subprocess,time,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
adb=root/'android-sdk/platform-tools/adb.exe'
base=[str(adb),'-s','emulator-5562']
package='com.lzx21.schedule.tju'
out=root/'.local-research/tju-lite';out.mkdir(parents=True,exist_ok=True)
def run(*args):
    return subprocess.run([*base,*args],capture_output=True,text=True,encoding='utf-8',errors='replace',check=True,timeout=20).stdout

def state():
    run('shell','uiautomator','dump','/data/local/tmp/tju-lite-ui.xml')
    return ET.fromstring(run('exec-out','cat','/data/local/tmp/tju-lite-ui.xml'))

def contains(tree,text):
    return any(n.get('text')==text or n.get('content-desc')==text for n in tree.iter('node'))

def tap(tree,text):
    found=next(n for n in tree.iter('node') if n.get('text')==text or n.get('content-desc')==text)
    left,top,right,bottom=map(int,re.findall(r'\d+',found.attrib['bounds']))
    run('shell','input','tap',str((left+right)//2),str((top+bottom)//2))

def wait_text(text):
    for _ in range(4):
        tree=state()
        if contains(tree,text):return tree
        time.sleep(.3)
    raise RuntimeError('Expected UI label not available: '+text)

parser=argparse.ArgumentParser()
parser.add_argument('--school-captcha', action='store_true', help='Open official login and inspect only whether the captcha image appears')
parser.add_argument('--legacy', action='store_true', help='Check the 0.1.0 validation release')
args=parser.parse_args()
results={}
run('shell','am','start','-W','-f','0x24000000','-n',package+'/com.lzx21.schedule.MainActivity')
main=wait_text('识别')
results['homeAndAIEntry']=True
results['schoolSyncEntry']=contains(main,'同步课表') != args.legacy
results['twelvePeriodsVisible']=contains(main,'12')
packages=run('shell','pm','list','packages','com.lzx21.schedule')
results['coexistsWithOriginal']='package:com.lzx21.schedule\n' in packages and 'package:'+package in packages
with (out/'home.png').open('wb') as f:subprocess.run([*base,'exec-out','screencap','-p'],stdout=f,check=True,timeout=15)
tap(main,'识别');message=wait_text('消息收件箱')
results['messageScreen']=contains(message,'待处理') and contains(message,'粘贴识别')
tap(message,'识别设置');preferences=wait_text('设置 DeepSeek 密钥')
tap(preferences,'设置 DeepSeek 密钥');config=wait_text('API 密钥')
results['aiSettings']=contains(config,'未注明时长时的预设（分钟）')
run('shell','input','keyevent','4');wait_text('设置 DeepSeek 密钥')
run('shell','input','keyevent','4');wait_text('消息收件箱')
run('shell','input','keyevent','4');main=wait_text('识别')
tap(main,'设置');settings=wait_text('保存')
resources=[n for f in (root/'core/src/main/res/values').glob('*.xml') for n in ET.parse(f).getroot()]
refresh=next(n.text for n in resources if n.get('name')=='settings_refresh')
results['settingsNoSchoolSync']=not contains(settings,refresh)
results['settingsOpenedInTju']=package in run('shell','dumpsys','activity','activities').split('mResumedActivity:')[-1]
run('shell','input','keyevent','4')
if args.school_captcha:
    main=wait_text('识别')
    tap(main,'同步课表')
    wait_text('天津大学课表导入')
    results['schoolCaptchaVisible']=False
    for _ in range(12):
        login=state()
        if contains(login,'学校图形验证码'):
            results['schoolCaptchaVisible']=contains(login,'统一认证账号') and contains(login,'登录并读取课表')
            break
        if contains(login,'重新获取验证码'):
            results['schoolCaptchaFeedback']=[node.get('text') for node in login.iter('node')
                if node.get('text','').startswith(('连接学校','学校认证','未能读取验证码','学校拒绝访问'))]
            break
        time.sleep(.5)
pid=run('shell','pidof',package).strip().split()[0]
crash=run('logcat','-b','crash','-d','-v','brief','--pid='+pid)
results['noProcessCrash']='FATAL EXCEPTION' not in crash
results['actualCloudRequestTested']=False
results['passed']=all(v for k,v in results.items() if k not in ['actualCloudRequestTested','schoolCaptchaFeedback'])
(out/('school-smoke.json' if args.school_captcha else 'smoke.json')).write_text(json.dumps(results,indent=2)+'\n',encoding='utf-8')
print(json.dumps(results))
raise SystemExit(0 if results['passed'] else 1)
