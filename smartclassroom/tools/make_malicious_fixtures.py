"""Hostile PPTX/PDF files for the security tests. Each one starts from the clean lesson.pptx
and replaces one part. python3 tools/make_malicious_fixtures.py <fixtures dir>"""
import sys, os, zipfile, zlib, struct, io
d = sys.argv[1]; src = os.path.join(d, 'lesson.pptx'); out = os.path.join(d, 'hostile'); os.makedirs(out, exist_ok=True)
P = 'xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"'

def rewrite(name, replace=None, extra=None, stream=None):
    """Copy lesson.pptx; replace parts (name -> bytes); add parts; stream: (name, generator of chunks)."""
    with zipfile.ZipFile(src) as zi, zipfile.ZipFile(os.path.join(out, name), 'w', zipfile.ZIP_DEFLATED) as zo:
        for it in zi.infolist():
            if replace and it.filename in replace: zo.writestr(it.filename, replace[it.filename])
            elif stream and it.filename == stream[0]:
                zinfo = zipfile.ZipInfo(it.filename); zinfo.compress_type = zipfile.ZIP_DEFLATED
                with zo.open(zinfo, "w", force_zip64=True) as w:
                    for ch in stream[1](): w.write(ch)
            else: zo.writestr(it, zi.read(it.filename))
        for k, v in (extra or {}).items(): zo.writestr(k, v)

def slide(body): return f'<?xml version="1.0" encoding="UTF-8" standalone="yes"?><p:sld {P}><p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>{body}</p:spTree></p:cSld></p:sld>'

def sp(i, x=0, y=0, cx=914400, cy=914400, text=''):
    t = f'<p:txBody><a:bodyPr/><a:p><a:r><a:t>{text}</a:t></a:r></a:p></p:txBody>' if text else ''
    return f'<p:sp><p:nvSpPr><p:cNvPr id="{i}" name="s{i}"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="{x}" y="{y}"/><a:ext cx="{cx}" cy="{cy}"/></a:xfrm><a:prstGeom prst="rect"/><a:solidFill><a:srgbClr val="4472C4"/></a:solidFill></p:spPr>{t}</p:sp>'

# 1. XML entity expansion ("billion laughs") in a slide.
lol = '<?xml version="1.0"?><!DOCTYPE p:sld [<!ENTITY a "AAAAAAAAAAAAAAAAAAAA">' + ''.join(f'<!ENTITY {chr(98+i)} "' + ('&' + chr(97+i) + ';') * 20 + '">' for i in range(8)) + ']>'
rewrite('billion_laughs.pptx', {'ppt/slides/slide1.xml': lol + slide(sp(2, text='&i;'))[slide(sp(2)).index('<p:sld'):]})
# 2. External entity (XXE) pointing at a device file.
xxe = '<?xml version="1.0"?><!DOCTYPE p:sld [<!ENTITY x SYSTEM "file:///proc/self/status">]>'
rewrite('xxe.pptx', {'ppt/slides/slide1.xml': xxe + slide(sp(2, text='&x;'))[slide(sp(2)).index('<p:sld'):]})
# 3. Zip bomb: a 300 MB slide part (whitespace) that compresses to well under 1 MB.
def bomb():
    yield slide('')[:-len('</p:spTree></p:cSld></p:sld>')].encode()
    chunk = b' ' * (1 << 20)
    for _ in range(300): yield chunk
    yield b'</p:spTree></p:cSld></p:sld>'
rewrite('zip_bomb.pptx', stream=('ppt/slides/slide1.xml', bomb))
# 4. Extreme nesting: 50 000 nested groups.
n = 50000
grp_open = '<p:grpSp><p:nvGrpSpPr><p:cNvPr id="9" name="g"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>'
rewrite('deep_nesting.pptx', {'ppt/slides/slide1.xml': slide(grp_open * n + sp(2) + '</p:grpSp>' * n)})
# 5. Image that declares 20000 x 20000 pixels (1.6 GB as ARGB), drawn in a gigantic box.
def png(w, h):
    raw = zlib.compressobj(9); data = bytearray(); row = b'\x00' + b'\x00' * w
    for _ in range(h): data += raw.compress(row)
    data += raw.flush()
    def chunk(t, b): return struct.pack('>I', len(b)) + t + b + struct.pack('>I', zlib.crc32(t + b) & 0xffffffff)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', struct.pack('>IIBBBBB', w, h, 8, 0, 0, 0, 0)) + chunk(b'IDAT', bytes(data)) + chunk(b'IEND', b'')
pic = '<p:pic><p:nvPicPr><p:cNvPr id="5" name="big"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="rIdBig"/><a:stretch><a:fillRect/></a:stretch></p:blipFill><p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="900000000000" cy="900000000000"/></a:xfrm><a:prstGeom prst="rect"/></p:spPr></p:pic>'
with zipfile.ZipFile(src) as z: rels = z.read('ppt/slides/_rels/slide1.xml.rels').decode()
rels_big = rels.replace('</Relationships>', '<Relationship Id="rIdBig" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/huge.png"/>'
    '<Relationship Id="rIdTrav" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../../../../../../data/data/com.alborai.classroom/databases/alborai.db"/>'
    '<Relationship Id="rIdNet" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="http://198.51.100.7/track.png" TargetMode="External"/></Relationships>')
trav = '<p:pic><p:nvPicPr><p:cNvPr id="6" name="t"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="rIdTrav"/></p:blipFill><p:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="914400" cy="914400"/></a:xfrm></p:spPr></p:pic>'
net = '<p:pic><p:nvPicPr><p:cNvPr id="7" name="n"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:link="rIdNet" r:embed="rIdNet"/></p:blipFill><p:spPr><a:xfrm><a:off x="914400" y="0"/><a:ext cx="914400" cy="914400"/></a:xfrm></p:spPr></p:pic>'
rewrite('huge_image.pptx', {'ppt/slides/slide1.xml': slide(pic), 'ppt/slides/_rels/slide1.xml.rels': rels_big}, {'ppt/media/huge.png': png(20000, 20000)})
rewrite('path_traversal.pptx', {'ppt/slides/slide1.xml': slide(trav + net), 'ppt/slides/_rels/slide1.xml.rels': rels_big})
# 6. Absurd slide size (aspect 1:100000) and negative/zero sizes.
with zipfile.ZipFile(src) as z: pres = z.read('ppt/presentation.xml').decode()
import re
rewrite('giant_slide.pptx', {'ppt/presentation.xml': re.sub(r'<p:sldSz[^>]*/>', '<p:sldSz cx="9144" cy="914400000000"/>', pres)})
rewrite('zero_slide.pptx', {'ppt/presentation.xml': re.sub(r'<p:sldSz[^>]*/>', '<p:sldSz cx="0" cy="-5"/>', pres)})
# 7. Giant table: 3000 rows x 80 columns.
rows = ''.join('<a:tr h="10000">' + '<a:tc><a:txBody><a:bodyPr/><a:p><a:r><a:t>9</a:t></a:r></a:p></a:txBody><a:tcPr/></a:tc>' * 80 + '</a:tr>' for _ in range(3000))
tbl = f'<p:graphicFrame><p:nvGraphicFramePr><p:cNvPr id="8" name="t"/><p:cNvGraphicFramePr/><p:nvPr/></p:nvGraphicFramePr><p:xfrm><a:off x="0" y="0"/><a:ext cx="12000000" cy="6000000"/></p:xfrm><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/table"><a:tbl><a:tblPr/><a:tblGrid>' + '<a:gridCol w="150000"/>' * 80 + f'</a:tblGrid>{rows}</a:tbl></a:graphicData></a:graphic></p:graphicFrame>'
rewrite('giant_table.pptx', {'ppt/slides/slide1.xml': slide(tbl)})
# 8. 100 000 shapes on one slide.
rewrite('many_shapes.pptx', {'ppt/slides/slide1.xml': slide(''.join(sp(i + 10, (i % 300) * 40000, (i // 300) * 20000, 30000, 15000) for i in range(100000)))})
# 9. Thousands of slides referenced (only the first exists).
ids = ''.join(f'<p:sldId id="{256 + i}" r:id="rId2"/>' for i in range(5000))
rewrite('many_slides.pptx', {'ppt/presentation.xml': re.sub(r'<p:sldIdLst>.*?</p:sldIdLst>', '<p:sldIdLst>' + ids + '</p:sldIdLst>', pres, flags=re.S)})
for f in sorted(os.listdir(out)): print(f, os.path.getsize(os.path.join(out, f)))
