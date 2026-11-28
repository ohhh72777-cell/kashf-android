"""Generates test decks/PDFs used by unit and device tests.
python3 tools/make_fixtures.py <outdir>
"""
import sys, os, io, copy
from pptx import Presentation
from pptx.util import Emu, Pt, Inches
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import PP_ALIGN
from lxml import etree
from PIL import Image, ImageDraw, ImageFont

out = sys.argv[1]; os.makedirs(out, exist_ok=True)
NS = {'a': 'http://schemas.openxmlformats.org/drawingml/2006/main',
      'p': 'http://schemas.openxmlformats.org/presentationml/2006/main',
      'r': 'http://schemas.openxmlformats.org/officeDocument/2006/relationships'}

def rtl(par):
    pPr = par._p.get_or_add_pPr(); pPr.set('rtl', '1'); pPr.set('algn', 'r')

def add_text(slide, x, y, w, h, lines, size=28, bold=False, color=None, align='r', is_rtl=True, bullets=False):
    tb = slide.shapes.add_textbox(Inches(x), Inches(y), Inches(w), Inches(h))
    tf = tb.text_frame; tf.word_wrap = True
    for i, line in enumerate(lines):
        par = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        r = par.add_run(); r.text = line; r.font.size = Pt(size); r.font.bold = bold
        r.font._rPr.get_or_add_latin().set('typeface', 'Arial')
        cs = etree.SubElement(r.font._rPr, '{%s}cs' % NS['a']); cs.set('typeface', 'Traditional Arabic' if bold else 'Arial')
        if color: r.font.color.rgb = RGBColor.from_string(color)
        pPr = par._p.get_or_add_pPr()
        if is_rtl: pPr.set('rtl', '1')
        pPr.set('algn', align)
        if bullets:
            pPr.set('marL', '457200'); pPr.set('indent', '-342900')
            bu = etree.SubElement(pPr, '{%s}buChar' % NS['a']); bu.set('char', '•')
    return tb

prs = Presentation(); prs.slide_width = Inches(13.333); prs.slide_height = Inches(7.5)
blank = prs.slide_layouts[6]; title_layout = prs.slide_layouts[0]

# 1. Title slide with placeholders (inheritance from layout/master)
s = prs.slides.add_slide(title_layout)
s.shapes.title.text = 'الوحدة الأولى: المعادلات من الدرجة الثانية'
rtl(s.shapes.title.text_frame.paragraphs[0])
s.placeholders[1].text = 'الصف الثالث الإعدادي — أ/ البرعي'
rtl(s.placeholders[1].text_frame.paragraphs[0])

# 2. Arabic bullets + mixed numbers + latin
s = prs.slides.add_slide(blank)
add_text(s, 0.6, 0.4, 12, 1.0, ['خطوات حل المعادلة'], size=40, bold=True, color='0F4C81')
add_text(s, 0.6, 1.6, 12, 5, ['نضع المعادلة على الصورة العامة: أس² + ب س + جـ = ٠',
    'نحسب المميز Δ = ب² − ٤ أ جـ', 'إذا كان Δ > 0 فللمعادلة جذران حقيقيان مختلفان',
    'Example: x² − 5x + 6 = 0  ⇒  x = 2 or x = 3'], size=28, bullets=True)

# 3. Shapes: triangle, circle, arrow, rectangle with text, line with arrow
s = prs.slides.add_slide(blank)
add_text(s, 0.6, 0.3, 12, 0.9, ['الأشكال الهندسية'], size=36, bold=True)
sh = s.shapes.add_shape(MSO_SHAPE.ISOSCELES_TRIANGLE, Inches(1), Inches(1.6), Inches(3), Inches(2.6))
sh.fill.solid(); sh.fill.fore_color.rgb = RGBColor(0xF2, 0xA9, 0x00); sh.text_frame.text = 'مثلث'
sh = s.shapes.add_shape(MSO_SHAPE.OVAL, Inches(5), Inches(1.6), Inches(2.6), Inches(2.6))
sh.fill.solid(); sh.fill.fore_color.rgb = RGBColor(0x2E, 0x7D, 0x32); sh.text_frame.text = 'دائرة'
sh = s.shapes.add_shape(MSO_SHAPE.RIGHT_ARROW, Inches(8.5), Inches(2.2), Inches(3.5), Inches(1.4))
sh = s.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, Inches(1), Inches(4.8), Inches(5), Inches(1.6))
sh.text_frame.text = 'مستطيل بزوايا مستديرة'
ln = s.shapes.add_connector(1, Inches(7), Inches(5.6), Inches(12), Inches(5.6))
ln.line.width = Pt(4); ln.line.color.rgb = RGBColor(0xC6, 0x28, 0x28)
lnx = ln.line._get_or_add_ln(); te = etree.SubElement(lnx, '{%s}tailEnd' % NS['a']); te.set('type', 'triangle')

# 4. Table (RTL) with header style
s = prs.slides.add_slide(blank)
add_text(s, 0.6, 0.3, 12, 0.9, ['جدول القيم'], size=36, bold=True)
rows, cols = 4, 4
tbl = s.shapes.add_table(rows, cols, Inches(1.5), Inches(1.6), Inches(10), Inches(3.5)).table
tbl._tbl.tblPr.set('rtl', '1')
data = [['س', '-١', '٠', '١'], ['ص = س²', '١', '٠', '١'], ['ص = ٢س + ١', '-١', '١', '٣'], ['الملاحظة', 'سالب', 'صفر', 'موجب']]
for r in range(rows):
    for c in range(cols):
        cell = tbl.cell(r, c); cell.text = data[r][c]
        p = cell.text_frame.paragraphs[0]; p.alignment = PP_ALIGN.CENTER
        p._p.get_or_add_pPr().set('rtl', '1')
        for run in p.runs: run.font.size = Pt(24)

# 5. Picture + group
s = prs.slides.add_slide(blank)
add_text(s, 0.6, 0.3, 12, 0.9, ['صورة ومجموعة أشكال'], size=36, bold=True)
img = Image.new('RGB', (800, 500), (230, 240, 255)); d = ImageDraw.Draw(img)
for i in range(0, 800, 40): d.line([(i, 0), (i, 500)], fill=(200, 210, 230))
d.ellipse([250, 100, 550, 400], outline=(15, 76, 129), width=8); d.line([(400, 250), (550, 250)], fill=(198, 40, 40), width=6)
buf = io.BytesIO(); img.save(buf, 'PNG'); buf.seek(0)
s.shapes.add_picture(buf, Inches(0.8), Inches(1.5), Inches(6), Inches(3.75))
grp = s.shapes.add_group_shape()
a = grp.shapes.add_shape(MSO_SHAPE.RECTANGLE, Inches(7.5), Inches(1.8), Inches(2), Inches(1.5)); a.fill.solid(); a.fill.fore_color.rgb = RGBColor(0x5B, 0x9B, 0xD5)
b = grp.shapes.add_shape(MSO_SHAPE.OVAL, Inches(9.8), Inches(3.4), Inches(2), Inches(2)); b.fill.solid(); b.fill.fore_color.rgb = RGBColor(0xED, 0x7D, 0x31)

# 6. Equation (OMML with picture fallback, as PowerPoint saves it) + click animations
s = prs.slides.add_slide(blank)
add_text(s, 0.6, 0.3, 12, 0.9, ['القانون العام'], size=36, bold=True)
eq = Image.new('RGBA', (1300, 220), (255, 255, 255, 0)); d = ImageDraw.Draw(eq)
try: f = ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf', 72)
except Exception: f = ImageFont.load_default()
d.text((20, 60), 'x = (−b ± √(b²−4ac)) / 2a', fill=(0, 0, 0, 255), font=f)
buf = io.BytesIO(); eq.save(buf, 'PNG'); buf.seek(0)
pic = s.shapes.add_picture(buf, Inches(2), Inches(1.8), Inches(9), Inches(2.2))
# Wrap the picture in mc:AlternateContent with an a14 math Choice, like PowerPoint does.
MC = 'http://schemas.openxmlformats.org/markup-compatibility/2006'
A14 = 'http://schemas.microsoft.com/office/drawing/2010/main'
M = 'http://schemas.openxmlformats.org/officeDocument/2006/math'
tree = pic._element.getparent(); idx = tree.index(pic._element)
ac = etree.Element('{%s}AlternateContent' % MC, nsmap={'mc': MC, 'a14': A14, 'm': M})
ch = etree.SubElement(ac, '{%s}Choice' % MC); ch.set('Requires', 'a14')
sp = etree.SubElement(ch, '{%s}sp' % NS['p'])
txb = etree.SubElement(sp, '{%s}txBody' % NS['p']); pp = etree.SubElement(txb, '{%s}p' % NS['a'])
m14 = etree.SubElement(pp, '{%s}m' % A14); om = etree.SubElement(m14, '{%s}oMathPara' % M); etree.SubElement(om, '{%s}oMath' % M)
fb = etree.SubElement(ac, '{%s}Fallback' % MC)
tree.remove(pic._element); fb.append(pic._element); tree.insert(idx, ac)
t1 = add_text(s, 1, 4.6, 11, 0.8, ['أولًا: نحدد قيم أ ، ب ، جـ'], size=28, color='C62828')
t2 = add_text(s, 1, 5.5, 11, 0.8, ['ثانيًا: نعوض في القانون'], size=28, color='2E7D32')
timing = '''<p:timing xmlns:p="%s"><p:tnLst><p:par><p:cTn id="1" dur="indefinite" restart="never" nodeType="tmRoot"><p:childTnLst>
<p:seq concurrent="1" nextAc="seek"><p:cTn id="2" dur="indefinite" nodeType="mainSeq"><p:childTnLst>
<p:par><p:cTn id="3" fill="hold"><p:childTnLst><p:par><p:cTn id="4" fill="hold"><p:childTnLst>
<p:par><p:cTn id="5" presetID="10" presetClass="entr" presetSubtype="0" fill="hold" nodeType="clickEffect"><p:childTnLst>
<p:set><p:cBhvr><p:cTn id="6" dur="1" fill="hold"/><p:tgtEl><p:spTgt spid="%d"/></p:tgtEl><p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val="visible"/></p:to></p:set>
</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par>
<p:par><p:cTn id="7" fill="hold"><p:childTnLst><p:par><p:cTn id="8" fill="hold"><p:childTnLst>
<p:par><p:cTn id="9" presetID="10" presetClass="entr" presetSubtype="0" fill="hold" nodeType="clickEffect"><p:childTnLst>
<p:set><p:cBhvr><p:cTn id="10" dur="1" fill="hold"/><p:tgtEl><p:spTgt spid="%d"/></p:tgtEl><p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val="visible"/></p:to></p:set>
</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par>
</p:childTnLst></p:cTn><p:prevCondLst><p:cond evt="onPrev" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst><p:nextCondLst><p:cond evt="onNext" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq>
</p:childTnLst></p:cTn></p:par></p:tnLst></p:timing>''' % (NS['p'], t1.shape_id, t2.shape_id)
s._element.append(etree.fromstring(timing))
s.notes_slide.notes_text_frame.text = 'ملاحظة للمدرس: اسأل الطلاب عن إشارة المميز أولًا.'

# 7. Hidden slide (must be skipped)
s = prs.slides.add_slide(blank)
add_text(s, 1, 1, 10, 1, ['شريحة مخفية'], size=40)
s._element.set('show', '0')

# 8. Background colour + gradient + footer-ish text, LTR English
s = prs.slides.add_slide(blank)
bg = s.background.fill; bg.gradient(); bg.gradient_angle = 90
bg.gradient_stops[0].color.rgb = RGBColor(0x0F, 0x4C, 0x81); bg.gradient_stops[1].color.rgb = RGBColor(0x0A, 0x2F, 0x52)
add_text(s, 0.8, 2.5, 11.5, 2, ['Quadratic Equations — Summary', 'ملخص الوحدة'], size=44, bold=True, color='FFFFFF', align='ctr', is_rtl=False)

prs.save(os.path.join(out, 'lesson.pptx'))

# Legacy PPT signature (OLE2) and a corrupt file for the incompatible-file tests.
with open(os.path.join(out, 'legacy.ppt'), 'wb') as fh: fh.write(bytes([0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1]) + b'\0' * 504)
with open(os.path.join(out, 'corrupt.pptx'), 'wb') as fh: fh.write(b'PK\x03\x04garbage-not-a-zip' * 10)

# Multi-page PDF with Arabic + Latin text for PDF/search tests.
from reportlab.pdfgen import canvas as rl
from reportlab.lib.pagesizes import A4
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
pdfmetrics.registerFont(TTFont('DejaVu', '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'))
c = rl.Canvas(os.path.join(out, 'worksheet.pdf'), pagesize=A4)
for i in range(1, 41):
    c.setFont('DejaVu', 28); c.drawString(72, 760, f'Worksheet page {i}')
    c.setFont('DejaVu', 16); c.drawString(72, 720, f'Solve: x^2 - {i}x + {i-1} = 0')
    if i == 17: c.drawString(72, 690, 'Discriminant special case')
    c.rect(72, 300, 450, 350)
    c.showPage()
c.save()
print('ok')
