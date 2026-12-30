#!/usr/bin/env bash
# run.sh NAME CLASS [args]
cd /home/claude/work/review-out/fake; L=/home/claude/work/libs; SH="$L/x-api/classes.jar:$L/x-provider/classes.jar:$L/x-aidl/classes.jar:$L/x-shared/classes.jar"
N=$1; shift; timeout ${T:-120} java -Xverify:none -cp c-$N:fake.jar:$SH "$@" 2>&1 | grep -v "Picked up\|deprecated\|will likely be removed"
