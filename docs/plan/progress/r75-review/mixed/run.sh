#!/usr/bin/env bash
# run.sh TABLET PHONE FROM TO   (new|old)
cd /home/claude/work/rev/mixed; d=$(mktemp -d); mkdir -p $d/phone $d/tab; mkfifo $d/in; java -cp c-$2 com.tj.linkmeter.MixedServer $d/phone < $d/in > $d/port 2>/dev/null & exec 3>$d/in
for i in $(seq 50); do grep -q PORT $d/port && break; sleep 0.1; done; P=$(grep PORT $d/port | cut -d' ' -f2)
echo "== tablet $1, phone $2, stories $3 to $4"; java -cp c-$1 com.tj.linkmeter.MixedClient $P $d/phone $d/tab $3 $4 2>&1 | grep -v "^Picked" > $d/out; grep -v "stories (" $d/out | cut -c1-420 | head -${5:-8}; echo "lines: $(grep -vc 'stories (' $d/out)"; tail -1 $d/out; exec 3>&-; rm -rf $d
