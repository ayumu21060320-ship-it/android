"""Material Symbols (Rounded, Apache-2.0) の SVG を Android の VectorDrawable に変換する。

使い方: python3 tools/make_icons.py <svg-400 の rounded フォルダ> <res/drawable> name1 name2 ...
出力: ic_ms_<name>.xml (色は黒。使う側で色を付ける)
"""
import os
import re
import sys

src, dst = sys.argv[1], sys.argv[2]
for name in sys.argv[3:]:
    svg = open(os.path.join(src, name + '.svg')).read()
    paths = re.findall(r'<path d="([^"]+)"', svg)
    assert paths, name
    body = '\n'.join(f'        <path android:fillColor="#FF000000" android:pathData="{d}" />' for d in paths)
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Material Symbols Rounded "{name}" (Apache License 2.0, Google) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="960" android:viewportHeight="960">
    <group android:translateY="960">
{body}
    </group>
</vector>
'''
    open(os.path.join(dst, f'ic_ms_{name.replace("-", "_")}.xml'), 'w').write(xml)
