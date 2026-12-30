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
def box(t, last=False, tries=5):
    for _ in range(tries):
        x=dump()
        m=re.findall(r'(?:text|content-desc)="%s"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%re.escape(t),x)
        if m: return tuple(map(int,m[-1 if last else 0]))
        time.sleep(3)
    print("nicht gefunden:",t); print(re.findall(r'(?:text|content-desc)="([^"]+)"',x)); return None
def tap(t, last=False):
    b=box(t,last)
    if b: adb("shell","input","tap",str((b[0]+b[2])//2),str((b[1]+b[3])//2)); time.sleep(2)
    return b
adb("install","-r","-g",sys.argv[1])
adb("emu","geo","fix","13.10","52.35")
adb("shell","settings","put","system","time_12_24","24")
prefs="""<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name="theme">%s</string><boolean name="askedBattery" value="true"/><boolean name="bgLocHintOff" value="true"/><boolean name="pushUpdate" value="false"/><string name="selected">home</string><string name="places">[{"id":"home","name":"Nuthetal","subtitle":"Brandenburg","lat":52.35,"lon":13.10,"notify":false,"address":"Nuthetal"}]</string></map>"""
def start(theme):
    adb("shell","am","force-stop",P)
    subprocess.run(["adb","shell",f"run-as {P} sh -c 'mkdir -p shared_prefs; cat > shared_prefs/wn.xml'"],input=(prefs%theme).encode())
    adb("shell","am","start","-n",P+"/.MainActivity"); time.sleep(12)
for theme in ("DARK","LIGHT"):
    start(theme); t=theme.lower()
    tap("Radar", last=True); time.sleep(14); shot(t+"-1-jetzt")
    b=box("Zeit auf der Karte")
    if b:
        y=(b[1]+b[3])//2; w=b[2]-b[0]
        for k,f in enumerate((.55,.57,.59,.61)):
            adb("shell","input","tap",str(int(b[0]+w*f)),str(y)); time.sleep(2.5); shot(f"{t}-2-zeit{k}")
        adb("shell","input","swipe",str(int(b[0]+w*.6)),str(y),str(int(b[0]+w*.95)),str(y),"1500"); time.sleep(2); shot(t+"-3-gezogen")
    tap("Abspielen"); time.sleep(3); shot(t+"-4-laeuft"); tap("Anhalten")
    tap("Karte und Farben"); shot(t+"-5-menue")
    tap("Klassisch"); time.sleep(3); shot(t+"-6-klassisch")
    tap("Hell" if theme=="LIGHT" else "Satellit"); time.sleep(8); shot(t+"-7-stil")
    adb("shell","input","tap","300","1100"); time.sleep(1)
    tap("Jetzt", last=False); time.sleep(2)
    tap("Gewitter"); time.sleep(15); shot(t+"-8-gewitter")
print(adb("logcat","-d","-s","AndroidRuntime:E")[-4000:])
