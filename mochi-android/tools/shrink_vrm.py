"""VRM(glb)のテクスチャを小さくする。スマホのメモリ(GPU)を食いすぎないように。

使い方: python3 tools/shrink_vrm.py 入力.vrm 出力.vrm [最大サイズ=1024]
- 最大サイズより大きい画像を縮める(縦横比はそのまま)
- サムネイルは 256 にする
"""
import io
import json
import struct
import sys

from PIL import Image


def main(src, dst, max_side=1024):
    d = open(src, 'rb').read()
    assert d[:4] == b'glTF'
    jlen, = struct.unpack('<I', d[12:16])
    j = json.loads(d[20:20 + jlen])
    blen, = struct.unpack('<I', d[20 + jlen:24 + jlen])
    bin0 = d[28 + jlen:28 + jlen + blen]

    image_views = {im['bufferView']: im for im in j.get('images', []) if 'bufferView' in im}
    out = bytearray()
    for i, bv in enumerate(j['bufferViews']):
        start = bv.get('byteOffset', 0)
        chunk = bin0[start:start + bv['byteLength']]
        im = image_views.get(i)
        if im is not None:
            img = Image.open(io.BytesIO(chunk))
            limit = 256 if im.get('name') == 'Thumbnail' else max_side
            if max(img.size) > limit:
                k = limit / max(img.size)
                img = img.resize((max(1, round(img.width * k)), max(1, round(img.height * k))), Image.LANCZOS)
                buf = io.BytesIO()
                img.save(buf, 'PNG', optimize=True)
                chunk = buf.getvalue()
                im['mimeType'] = 'image/png'
        while len(out) % 4:
            out.append(0)
        bv['byteOffset'] = len(out)
        bv['byteLength'] = len(chunk)
        out += chunk
    while len(out) % 4:
        out.append(0)
    j['buffers'][0]['byteLength'] = len(out)

    js = json.dumps(j, ensure_ascii=False, separators=(',', ':')).encode()
    js += b' ' * ((4 - len(js) % 4) % 4)
    total = 12 + 8 + len(js) + 8 + len(out)
    with open(dst, 'wb') as f:
        f.write(struct.pack('<4sII', b'glTF', 2, total))
        f.write(struct.pack('<I4s', len(js), b'JSON'))
        f.write(js)
        f.write(struct.pack('<I4s', len(out), b'BIN\0'))
        f.write(out)


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 1024)
