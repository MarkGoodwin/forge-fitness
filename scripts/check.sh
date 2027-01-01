#!/bin/bash
# Build and test with short output. Usage: scripts/check.sh [gradle tasks]
cd "$(dirname "$0")/.." || exit 1
export JAVA_HOME="${JAVA_HOME:-$HOME/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home}"
[ $# -eq 0 ] && set -- :app:testDebugUnitTest :app:assembleDebug
rm -rf app/build/test-results
./gradlew --console=plain "$@" > /tmp/forge-build.$$ 2>&1; code=$?
grep -E '^e: |^w: .*\.kt|FAILED$|BUILD |What went wrong|^Execution failed|^\* |AssertionError|Exception' /tmp/forge-build.$$ | grep -vE '^\* (Try|Get)' | sort -u | head -50
rm -f /tmp/forge-build.$$
python3 - <<'P'
import glob, xml.etree.ElementTree as ET
n = bad = 0
for p in glob.glob('app/build/test-results/**/*.xml', recursive=True):
    for c in ET.parse(p).getroot().iter('testcase'):
        n += 1
        for f in list(c.findall('failure')) + list(c.findall('error')):
            bad += 1; print('FAIL', c.get('classname').split('.')[-1], c.get('name'), '|', (f.get('message') or '')[:300])
if n: print(f'unit tests: {n} run, {bad} failed')
P
exit $code
