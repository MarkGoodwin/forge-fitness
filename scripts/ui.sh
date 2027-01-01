#!/bin/bash
# Small ADB helpers for checking the app on the emulator only.
#   ui.sh install | open | tap "<text or description>" | shot <file.png> | list | type "<text>" | back | swipe
ADB="$HOME/Library/Android/sdk/platform-tools/adb -s ${FORGE_DEVICE:-emulator-5554}"
cd "$(dirname "$0")/.." || exit 1
dump() { $ADB exec-out uiautomator dump /dev/tty 2>/dev/null | sed 's/UI hierchary.*//'; }
case "$1" in
  install) $ADB install -r app/build/outputs/apk/debug/app-debug.apk | tail -1 ;;
  open) $ADB shell am start -W -n dev.forge.fitness.debug/dev.forge.fitness.MainActivity | grep -E 'Status|Error' ;;
  list) dump | python3 -c "
import sys,re
for m in re.finditer(r'<node [^>]*>',sys.stdin.read()):
    n=m[0]; g=lambda a: (lambda x: x[1] or x[2] or '')(re.search(a+r'=(?:\"([^\"]*)\"|\x27([^\x27]*)\x27)',n)); t=g(' text'); d=g('content-desc'); b=re.search(r'bounds=\"([^\"]*)\"',n)[1]
    if t or d: print(b,t or '<'+d+'>')" ;;
  tap) dump > /tmp/forge-ui.xml; xy=$(python3 - "$2" "${3:-1}" <<'P'
import sys,re,html
want=sys.argv[1]; k=int(sys.argv[2]); hits=[]
for exact in (True,False):
    for m in re.finditer(r'<node [^>]*>',open('/tmp/forge-ui.xml').read()):
        n=m[0]
        for a in ('text','content-desc'):
            h=re.search(rf' {a}=(?:"([^"]*)"|\x27([^\x27]*)\x27)',n); v=html.unescape(h[1] or h[2] or '')
            if v and (v==want if exact else want in v):
                x1,y1,x2,y2=map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1])); hits.append(((x1+x2)//2,(y1+y2)//2)); break
    if hits: break
print(*hits[k-1]) if len(hits)>=k else sys.exit(1)
P
) && $ADB shell input tap $xy || { echo "not found: $2"; exit 1; } ;;
  type) $ADB shell input text "${2// /%s}" ;;
  back) $ADB shell input keyevent 4 ;;
  swipe) $ADB shell input swipe 540 1700 540 ${2:-700} 250 ;;
  shot) $ADB exec-out screencap -p > "$2" && sips -Z ${3:-1100} "$2" >/dev/null ;;
esac
