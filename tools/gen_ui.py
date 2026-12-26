# Nhúng web/index.html vào Ui.java. Chia nhỏ (mỗi hằng chuỗi Java tối đa 64 KB) rồi ghép lúc chạy.
import os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
html = open(os.path.join(root, 'web/index.html'), encoding='utf-8').read()
tool = open(os.path.join(root, 'tools/tao-key.html'), encoding='utf-8').read()
gs = open(os.path.join(root, 'tools/thong-ke.gs'), encoding='utf-8').read()

def lit(s):
    return '"' + s.replace('\\', '\\\\').replace('"', '\\"').replace('\n', '\\n') + '"'

chunks, cur = [], ''
for line in html.split('\n'):
    if len((cur + line).encode('utf-8')) > 20000:
        chunks.append(cur); cur = ''
    cur += line + '\n'
chunks.append(cur)
parts = []
for i, c in enumerate(chunks):
    lines = c.split('\n')
    body = '\n'.join('        + ' + lit(l + '\n') for l in lines[:-1]) or '        + ""'
    parts.append('    private static final String P%d = ""\n%s;\n' % (i, body))
java = ('package vn.r1.troly;\n\n/** Trang điều khiển (sinh tự động từ web/index.html bởi tools/gen_ui.py). */\nfinal class Ui {\n'
        + ''.join(parts)
        + '    static final String HTML = new StringBuilder()' + ''.join('.append(P%d)' % i for i in range(len(chunks)))
        + '.toString();\n    /** Bảng tạo key, từ tools/tao-key.html. */\n    static final String KEYTOOL = ' + '\n        + '.join(lit(l + '\n') for l in tool.split('\n')) + ';\n    /** Mã dán vào Google Sheet của chủ app, từ tools/thong-ke.gs. */\n    static final String GS = ' + '\n        + '.join(lit(l + '\n') for l in gs.split('\n')) + ';\n}\n')
open(os.path.join(root, 'src/vn/r1/troly/Ui.java'), 'w', encoding='utf-8').write(java)
print('Ui.java: %d phần, %d byte HTML' % (len(chunks), len(html.encode('utf-8'))))
