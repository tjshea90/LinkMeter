#!/usr/bin/env bash
# Type-checks the whole app with javac.   tc.sh TREE
T="${1:-/home/claude/linkmeter}"; L=/home/claude/work/libs; o=$(mktemp -d); mkdir -p "$o/r"
python3 - "$T" "$o/r/R.java" <<'P'
import re,sys,glob,collections
T,out=sys.argv[1:]
r=collections.defaultdict(set)
for f in glob.glob(T+"/app/src/main/java/**/*.java",recursive=True):
    for m in re.finditer(r"(?<![\w.])R\.(\w+)\.(\w+)",open(f,encoding="utf-8").read()): r[m.group(1)].add(m.group(2))
open(out,"w").write("package com.tj.linkmeter;\nfinal class R{\n"+"".join("static final class %s{%s}\n"%(k,"".join("static final int %s=1;"%x for x in sorted(v))) for k,v in r.items())+"}\n")
P
find "$T/app/src/main/java" -name '*.java' > "$o/files"
javac -proc:none -nowarn -encoding UTF-8 -Xmaxerrs 60 -d "$o/c" -cp "$L/android14.jar:$L/x-api/classes.jar:$L/x-provider/classes.jar:$L/x-aidl/classes.jar:$L/x-shared/classes.jar" "$o/r/R.java" @"$o/files" 2>&1 | grep -v "^Picked up\|^Note:" ; rc=${PIPESTATUS[0]}
rm -rf "$o"; echo "type check exit $rc"; exit $rc
