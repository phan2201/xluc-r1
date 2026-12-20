# Tạo demo/demo.html: giao diện thật + giả lập loa (web/demo-mock.js) để xem mà không cần loa
import os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
html = open(os.path.join(root, 'web/index.html'), encoding='utf-8').read()
mock = open(os.path.join(root, 'web/demo-mock.js'), encoding='utf-8').read()
banner = ('<div style="background:#fde68a;color:#78350f;text-align:center;padding:6px;font-size:13px;position:relative;z-index:7">'
          'DEMO giao diện — dữ liệu giả lập, không kết nối loa thật</div>')
html = html.replace('<body>', '<body>\n' + banner, 1).replace('<script>', '<script>\n' + mock + '\n</script>\n<script>', 1)
os.makedirs(os.path.join(root, 'demo'), exist_ok=True)
open(os.path.join(root, 'demo/demo.html'), 'w', encoding='utf-8').write(html)
print('demo/demo.html')
