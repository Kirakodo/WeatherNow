import subprocess, time, re, sys
P="de.kirakodo.weathernow"
def adb(*a, out=False):
    r=subprocess.run(["adb",*a],capture_output=True)
    return r.stdout if out else r.stdout.decode(errors="replace")
def shot(n):
    b=adb("exec-out","screencap","-p",out=True)
    if not b: sys.exit("Emulator weg bei "+n)
    open(f"vorschau/{n}.png","wb").write(b); print("shot",n,flush=True)
def dump():
    adb("shell","uiautomator","dump","/sdcard/u.xml"); return adb("shell","cat","/sdcard/u.xml")
def tap(t, last=False, tries=5):
    for _ in range(tries):
        x=dump()
        m=re.findall(r'(?:text|content-desc)="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%re.escape(t),x)
        if m:
            a,b,c,d=map(int,m[-1 if last else 0]); adb("shell","input","tap",str((a+c)//2),str((b+d)//2)); time.sleep(2); return True
        time.sleep(3)
    print("nicht gefunden:",t); print(re.findall(r'text="([^"]+)"',x)); return False
adb("install","-r","-g",sys.argv[1])
adb("shell","dumpsys","deviceidle","whitelist","+"+P)
adb("emu","geo","fix","13.405","52.52")
adb("shell","settings","put","system","time_12_24","24")
prefs="""<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name="theme">%s</string><boolean name="pushStorm" value="true"/><boolean name="askedBattery" value="true"/><boolean name="bgLocHintOff" value="true"/><boolean name="pushUpdate" value="false"/><string name="selected">home</string><string name="places">[{"id":"gps","name":"Mein Standort","subtitle":"Berlin","lat":52.52,"lon":13.405,"notify":false,"address":""},{"id":"home","name":"Berlin","subtitle":"Berlin","lat":52.52,"lon":13.405,"notify":true,"address":"Berlin"}]</string></map>"""
def start(theme):
    adb("shell","am","force-stop",P)
    subprocess.run(["adb","shell",f"run-as {P} sh -c 'mkdir -p shared_prefs; cat > shared_prefs/wn.xml'"],input=(prefs%theme).encode())
    adb("shell","am","start","-n",P+"/.MainActivity"); time.sleep(12)
for theme in ("DARK","LIGHT"):
    start(theme); t=theme.lower()
    if theme=="DARK":
        time.sleep(25); adb("shell","cmd","statusbar","expand-notifications"); time.sleep(3); shot("push"); adb("shell","cmd","statusbar","collapse"); time.sleep(2)
    shot(t+"-jetzt")
    tap("Radar", last=True); time.sleep(1); shot(t+"-radar-0"); time.sleep(8); shot(t+"-radar-aus")
    if theme=="LIGHT": tap("Hell")
    tap("Gewitter"); time.sleep(20); shot(t+"-karte")
    tap("Info ausblenden"); time.sleep(3); shot(t+"-karte-ohne-info")
    tap("Gewitter"); time.sleep(3); shot(t+"-gewitter-aus")
    tap("Jetzt", last=True)
    adb("shell","input","tap","1010","200"); time.sleep(3); shot(t+"-oben")
    for _ in range(3):
        if 'schaltest' in dump(): break
        adb("shell","input","swipe","540","1800","540","1200","600"); time.sleep(2)
    shot(t+"-einstellungen")
print(adb("logcat","-d","-s","AndroidRuntime:E")[-4000:])
print(adb("logcat","-d","-v","time","-s","WNVorschau:I")[-4000:])
