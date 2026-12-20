# Nhúng các chứng chỉ gốc (certs/*.pem) vào CaCerts.java
import os, glob
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
pems = []
for f in sorted(glob.glob(os.path.join(root, 'certs', '*.pem'))):
    pems.append((os.path.basename(f), open(f).read().strip()))
out = ['package vn.r1.troly;', '', '/** Chứng chỉ gốc mới (sinh tự động bởi tools/gen_ca.py). */',
       'final class CaCerts {', '    static final String[] PEM = {']
for name, pem in pems:
    out.append('        // ' + name)
    out.append('        "' + pem.replace('\n', '\\n') + '",')
out += ['    };', '}', '']
open(os.path.join(root, 'src/vn/r1/troly/CaCerts.java'), 'w').write('\n'.join(out))
