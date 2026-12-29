#!/usr/bin/env bash
# build.sh TREE NAME   compiles the app of TREE and its preview tests into c/NAME
T=$1; N=$2; L=/home/claude/work/libs; H=/home/claude/work/rev/robo; O=$H/c/$N
rm -rf "$O"; mkdir -p "$O/r" "$O/app" "$O/test"
python3 - "$T" "$O/r/R.java" <<'P'
import re,sys,glob,collections
T,out=sys.argv[1:]
r=collections.defaultdict(set)
for f in glob.glob(T+"/app/src/main/java/**/*.java",recursive=True)+glob.glob(T+"/tools/uipreview/app/src/test/java/**/*.java",recursive=True):
    for m in re.finditer(r"(?<![\w.])R\.(\w+)\.(\w+)",open(f,encoding="utf-8").read()): r[m.group(1)].add(m.group(2))
n=0x7f010000
s="package com.tj.linkmeter;\nfinal class R{\n"
for k,v in sorted(r.items()):
    s+="static final class %s{"%k
    for x in sorted(v):
        n+=1; s+="static final int %s=%d;"%(x,n)
    s+="}\n"
open(out,"w").write(s+"}\n")
P
SH="$L/x-api/classes.jar:$L/x-provider/classes.jar:$L/x-aidl/classes.jar:$L/x-shared/classes.jar"
javac -proc:none -nowarn -encoding UTF-8 -Xmaxerrs 40 -d "$O/app" -cp "$L/android14.jar:$SH" "$O/r/R.java" $(find "$T/app/src/main/java" -name '*.java') 2>&1 | grep -v "^Picked up\|^Note:"
LIB=$(ls $H/lib/*.jar | tr '\n' ':')
javac -proc:none -nowarn -encoding UTF-8 -Xmaxerrs 40 -d "$O/test" -cp "$O/app:$L/android14.jar:$H/c/stubs:$LIB:$SH" $(find "$T/tools/uipreview/app/src/test/java" -name '*.java') $(find $H/mine -name '*.java' 2>/dev/null) 2>&1 | grep -v "^Picked up\|^Note:"
mkdir -p "$O/run"
python3 - "$T/app/src/main/AndroidManifest.xml" "$O/run/AndroidManifest.xml" <<'P'
import re,sys
s=open(sys.argv[1],encoding='utf-8').read().replace('${applicationId}','com.tj.linkmeter')
s=re.sub(r'\sandroid:(theme|icon|roundIcon|label|logo|banner|resource|dataExtractionRules|fullBackupContent|networkSecurityConfig|localeConfig|description)="@[^"]*"','',s)
if 'package=' not in s: s=s.replace('<manifest','<manifest package="com.tj.linkmeter"',1)
open(sys.argv[2],'w').write(s)
P
echo "built $N: $(find $O/app -name '*.class' | wc -l) app classes, $(find $O/test -name '*.class' | wc -l) test classes"
