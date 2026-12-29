# Nhúng web/index.html vào Ui.java. Chia nhỏ (mỗi hằng chuỗi Java tối đa 64 KB) rồi ghép lúc chạy.
import json, os, re, sys
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
html = open(os.path.join(root, 'web/index.html'), encoding='utf-8').read()
tool = open(os.path.join(root, 'tools/tao-key.html'), encoding='utf-8').read()
gs = open(os.path.join(root, 'tools/thong-ke.gs'), encoding='utf-8').read()
# trang quản lý (tools/quan-ly.html) nằm luôn trong mã dán vào Google Sheet; phần ký key lấy từ tao-key.html cho khỏi có hai bản
web = open(os.path.join(root, 'tools/quan-ly.html'), encoding='utf-8').read()
key = tool[tool.index('/*KEY-BEGIN*/'):tool.index('/*KEY-END*/')]
pub = re.search(r'PUB = System\.getProperty\("r1\.keypub", "([0-9a-f]*)"\)|PUB = "([0-9a-f]*)"', open(os.path.join(root, 'src/vn/r1/troly/Activation.java'), encoding='utf-8').read())
web = web.replace('/*KEY*/', key).replace('/*PUB*/', pub[1] or pub[2])
assert "const TRANG = '';" in gs
gs = gs.replace("const TRANG = '';", 'const TRANG = ' + json.dumps(web, ensure_ascii=False).replace('\u2028', '\\u2028').replace('\u2029', '\\u2029') + ';')
if len(sys.argv) > 1: open(sys.argv[1], 'w', encoding='utf-8').write(gs)      # python3 tools/gen_ui.py <file.gs>: bản đủ để dán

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
        + '.toString();\n    /** Bảng tạo key, từ tools/tao-key.html. */\n    static final String KEYTOOL = ' + '\n        + '.join(lit(l + '\n') for l in tool.split('\n')) + ';\n    /** Mã dán vào Google Sheet của chủ app, từ tools/thong-ke.gs. */\n    static final String GS = new StringBuilder()' + ''.join('\n        .append(' + lit(gs[i:i + 8000]) + ')' for i in range(0, len(gs), 8000)) + '.toString();\n}\n')
open(os.path.join(root, 'src/vn/r1/troly/Ui.java'), 'w', encoding='utf-8').write(java)
print('Ui.java: %d phần, %d byte HTML' % (len(chunks), len(html.encode('utf-8'))))
