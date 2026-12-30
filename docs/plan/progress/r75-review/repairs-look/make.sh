#!/usr/bin/env bash
# make.sh TREE NAME : app classes + the project's pretend phone + my programs, against the real Android jar; run with fake.jar in its place
cd /home/claude/work/review-out/fake; T=$1; N=$2; rm -rf c-$N r-$N; mkdir -p c-$N r-$N
python3 - "$T" "r-$N/R.java" <<'P'
import re,sys,glob,collections
T,out=sys.argv[1:]
r=collections.defaultdict(set)
for f in glob.glob(T+"/app/src/main/java/**/*.java",recursive=True):
    for m in re.finditer(r"(?<![\w.])R\.(\w+)\.(\w+)",open(f,encoding="utf-8").read()): r[m.group(1)].add(m.group(2))
open(out,"w").write("package com.tj.linkmeter;\nfinal class R{\n"+"".join("static final class %s{%s}\n"%(k,"".join("static final int %s=1;"%x for x in sorted(v))) for k,v in r.items())+"}\n")
P
javac -proc:none -nowarn -encoding UTF-8 -d c-$N -cp "/home/claude/work/libs/android14.jar:/home/claude/work/libs/x-api/classes.jar:/home/claude/work/libs/x-provider/classes.jar:/home/claude/work/libs/x-aidl/classes.jar:/home/claude/work/libs/x-shared/classes.jar" src/fk/Fake.java >/dev/null 2>&1
javac -proc:none -nowarn -encoding UTF-8 -d c-$N -cp "c-$N:/home/claude/work/libs/android14.jar:/home/claude/work/libs/x-api/classes.jar:/home/claude/work/libs/x-provider/classes.jar:/home/claude/work/libs/x-aidl/classes.jar:/home/claude/work/libs/x-shared/classes.jar" r-$N/R.java $(find $T/app/src/main/java -name '*.java') $T/tools/uipreview/app/src/test/java/com/tj/linkmeter/PretendSms.java src/*.java 2>&1 | grep -A3 "error"
