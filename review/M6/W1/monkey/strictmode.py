#!/usr/bin/env python3
"""Group the StrictMode reports in a logcat file by cause: strictmode.py <log> [--count]"""
import re,sys,collections
blocks=[];cur=None
for line in open(sys.argv[1], errors='replace'):
    m=re.match(r'.*StrictMode\((\s*\d+)\): ?(.*)',line.rstrip())
    if not m: continue
    msg=m.group(2).strip()
    if 'policy violation' in msg: cur=[msg];blocks.append(cur)
    elif cur is not None: cur.append(msg)
c=collections.Counter()
for b in blocks:
    k=re.search(r'(\w+Violation)',b[0]); k=k.group(1) if k else '?'
    mine=[l[3:].replace('com.littyl.listenfor.','') for l in b if l.startswith('at ') and ('com.littyl' in l or 'listenfor.' in l)]
    other=[l[3:] for l in b if l.startswith('at ') and not l.startswith('at android.os.StrictMode') and 'java.lang.' not in l]
    c[(k, mine[0][:90] if mine else ('leakcanary' if any('leakcanary' in l or 'shark.' in l for l in b) else 'no app frame: '+' <- '.join(x[:80] for x in other[:3])))]+=1
if '--count' in sys.argv:
    # Reports with one of the app's own lines in the stack.
    print(sum(n for (k,a),n in c.items() if a != 'leakcanary' and not a.startswith('no app frame')))
else:
    for (k,a),n in sorted(c.items(), key=lambda x:-x[1]): print(n,k,'|',a)
