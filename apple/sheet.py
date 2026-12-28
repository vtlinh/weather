import base64, glob, io
from PIL import Image, ImageDraw

def sheet(name, pattern, cols, scale):
    files = sorted(sum((glob.glob(p) for p in pattern.split()), []))
    ims = []
    for f in files:
        i = Image.open(f).convert("RGBA")
        ims.append((f, i.resize((max(1, int(i.width * scale)), max(1, int(i.height * scale))))))
    if not ims:
        return
    w = max(i.width for _, i in ims) + 12
    h = max(i.height for _, i in ims) + 26
    s = Image.new("RGBA", (w * cols, h * ((len(ims) + cols - 1) // cols)), (120, 120, 130, 255))
    d = ImageDraw.Draw(s)
    for n, (f, i) in enumerate(ims):
        x, y = n % cols * w + 6, n // cols * h + 18
        s.paste(i, (x, y), i)
        d.text((x, y - 14), f, fill="white")
    out = io.BytesIO()
    s.convert("RGB").save(out, "JPEG", quality=80)
    data = base64.b64encode(out.getvalue()).decode()
    print("SHEET " + name)
    for k in range(0, len(data), 4000):
        print("DATA " + data[k:k + 4000])
    print("END")

sheet("main", "widget*.png everything*.png without*.png", 2, 1)
sheet("icons", "icons-*.png", 4, 0.5)
sheet("menu", "menu-*.png", 11, 2)
sheet("sky", "sky-*.png", 4, 0.5)
for n in range(1, 8):
    sheet(f"screen{n}", f"screen-{n}.png", 1, 1)
