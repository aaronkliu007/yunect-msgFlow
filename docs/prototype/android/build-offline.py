"""生成可传输到手机的单文件交互原型；不包含真实服务或用户数据。"""
from pathlib import Path

root = Path(__file__).resolve().parent
html = (root / 'index.html').read_text(encoding='utf-8')
css = (root / 'mobile.css').read_text(encoding='utf-8')
html = html.replace('<link rel="stylesheet" href="mobile.css">', f'<style>{css}</style>')
for name in ('mobile.js', 'details.js', 'browse.js'):
    code = (root / name).read_text(encoding='utf-8').replace('</script', '<\\/script')
    html = html.replace(f'<script src="{name}"></script>', f'<script>{code}</script>')
html = html.replace('<a href="../index.html">查看桌面版原型 ↗</a>', '')
output = root / 'msgFlow-Android-离线预览.html'
output.write_text(html, encoding='utf-8')
print(output)
