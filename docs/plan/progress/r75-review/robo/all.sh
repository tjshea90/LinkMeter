#!/usr/bin/env bash
N=$1; T=$2; H=/home/claude/work/rev/robo
for f in $(ls $T/tools/uipreview/app/src/test/java/com/tj/linkmeter/*Test.java); do c=$(basename $f .java); s=$(date +%s); timeout 900 $H/run.sh $N com.tj.linkmeter.$c > $H/log/$N-$c.log 2>&1; r=$(grep -aE "^OK \(|^Tests run:|^There w" $H/log/$N-$c.log | tr '\n' ' '); echo "$N $c $(( $(date +%s)-s ))s $r" >> $H/log/all-$N.txt; done; echo "$N finished" >> $H/log/all-$N.txt
