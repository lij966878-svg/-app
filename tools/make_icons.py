"""
生成启动图标 —— 5月21日主题（蓝底白色日历卡片 + 爱心 + 5·21）

输出：
  1. mipmap-{mdpi..xxxhdpi}/ic_launcher*.png  （API 23-25 回退）
  2. drawable/ic_launcher_foreground.png / ic_launcher_monochrome.png （自适应图标前景，108dp 等比例 432px）
  3. docs/icon-preview/icon-512.png 等预览

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

BLUE = (52, 133, 228)        # #3485E4
BLUE_DEEP = (42, 110, 200)
WHITE = (255, 255, 255)
TEXT_COLOR = (52, 133, 228)
HEART = (255, 92, 122)       # 粉红爱心

SS = 4  # 超采样

DENSITIES = {
    'mipmap-mdpi': 48,
    'mipmap-hdpi': 72,
    'mipmap-xhdpi': 96,
    'mipmap-xxhdpi': 144,
    'mipmap-xxxhdpi': 192,
}


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def find_font(size):
    candidates = [
        r'C:\Windows\Fonts\arialbd.ttf',
        r'C:\Windows\Fonts\segoeuib.ttf',
        r'C:\Windows\Fonts\msyhbd.ttc',
        r'C:\Windows\Fonts\simhei.ttf',
    ]
    for c in candidates:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, size)
            except Exception:
                pass
    return ImageFont.load_default()


def draw_heart(d, cx, cy, size, fill):
    """画一个爱心，size 为宽度"""
    x = cx
    y = cy
    r = size * 0.5
    # 两个圆 + 三角
    d.ellipse([x - r, y - r * 0.9, x, y + r * 0.1], fill=fill)
    d.ellipse([x, y - r * 0.9, x + r, y + r * 0.1], fill=fill)
    d.polygon([(x - r * 0.95, y - r * 0.1), (x + r * 0.95, y - r * 0.1), (x, y + r * 1.05)], fill=fill)


def draw_foreground(d, S, k):
    """在画布上画 108 视口的前景（白色日历卡片 + 5·21 + 爱心）"""
    def X(v): return (v - 54) * k + S / 2
    def Y(v): return (v - 54) * k + S / 2

    cream = WHITE

    # 日历卡片：24..84 x 24..84
    d.rounded_rectangle([X(24), Y(24), X(84), Y(84)], radius=X(10) - X(0) if X(0) else 10 * k, fill=cream)

    # 顶部装订条（蓝）
    d.rounded_rectangle([X(24), Y(24), X(84), Y(44)], radius=int(10 * k), fill=BLUE)
    d.rectangle([X(24), Y(36), X(84), Y(44)], fill=BLUE)

    # 两个装订环（白）
    for cx in (38, 70):
        d.ellipse([X(cx - 3), Y(32 - 3), X(cx + 3), Y(32 + 3)], fill=WHITE)

    # 爱心（左上角小装饰）
    draw_heart(d, X(33), Y(55), 9 * k, HEART)

    # 5·21 文字
    font = find_font(int(22 * k))
    text = "5·21"
    bbox = d.textbbox((0, 0), text, font=font)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    tx = X(62) - tw / 2
    ty = Y(62) - th / 2 - bbox[1]
    d.text((tx, ty), text, font=font, fill=TEXT_COLOR)


def draw_icon(size, shape='squircle', scale=1.12, with_background=True):
    S = size * SS
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    if with_background:
        bg = Image.new('RGBA', (S, S), (0, 0, 0, 0))
        bgd = ImageDraw.Draw(bg)
        for y in range(S):
            bgd.line([(0, y), (S, y)], fill=lerp(BLUE, BLUE_DEEP, y / max(1, S - 1)) + (255,))
        mask = Image.new('L', (S, S), 0)
        md = ImageDraw.Draw(mask)
        if shape == 'circle':
            md.ellipse([0, 0, S - 1, S - 1], fill=255)
        else:
            md.rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.22), fill=255)
        img.paste(bg, (0, 0), mask)

    k = (S / 108.0) * scale
    draw_foreground(d, S, k)
    return img.resize((size, size), Image.LANCZOS)


def main():
    made = []
    for folder, size in DENSITIES.items():
        out_dir = os.path.join(RES, folder)
        os.makedirs(out_dir, exist_ok=True)
        sq = draw_icon(size, 'squircle', 1.12)
        p = os.path.join(out_dir, 'ic_launcher.png')
        sq.save(p, 'PNG', optimize=True)
        made.append((os.path.relpath(p, ROOT), size))

        rd = draw_icon(size, 'circle', 1.12)
        p2 = os.path.join(out_dir, 'ic_launcher_round.png')
        rd.save(p2, 'PNG', optimize=True)
        made.append((os.path.relpath(p2, ROOT), size))

    # 自适应图标前景：透明底 432px，对应 108dp × 4
    fg = draw_icon(432, 'squircle', 1.0, with_background=False)
    # 自适应前景需要透明底，直接画前景层
    S = 432
    canvas = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(canvas)
    k = (S / 108.0) * 1.12
    draw_foreground(d, S, k)
    pf = os.path.join(RES, 'drawable', 'ic_launcher_foreground.png')
    canvas.save(pf, 'PNG', optimize=True)
    made.append((os.path.relpath(pf, ROOT), 432))

    # 单色层（用于 Android 13 主题图标）：用前景剪影
    mono = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    dm = ImageDraw.Draw(mono)
    dm.rounded_rectangle([24 * k + (S - 108 * k) / 2, 24 * k + (S - 108 * k) / 2,
                          84 * k + (S - 108 * k) / 2, 84 * k + (S - 108 * k) / 2],
                         radius=int(10 * k), fill=(0, 0, 0, 255))
    # 挖掉内部文字区域留白（简单处理：中间留一个圆角矩形）
    # 实际上用整体剪影即可，系统染色后仍能辨认
    pm = os.path.join(RES, 'drawable', 'ic_launcher_monochrome.png')
    mono.save(pm, 'PNG', optimize=True)
    made.append((os.path.relpath(pm, ROOT), S))

    # 预览
    preview_dir = os.path.join(ROOT, 'docs', 'icon-preview')
    os.makedirs(preview_dir, exist_ok=True)
    big = draw_icon(512, 'squircle', 1.12)
    pb = os.path.join(preview_dir, 'icon-512.png')
    big.save(pb, 'PNG', optimize=True)
    made.append((os.path.relpath(pb, ROOT), 512))
    big_r = draw_icon(512, 'circle', 1.12)
    pbr = os.path.join(preview_dir, 'icon-512-round.png')
    big_r.save(pbr, 'PNG', optimize=True)
    made.append((os.path.relpath(pbr, ROOT), 512))

    print('生成完成：')
    for path, size in made:
        full = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full) / 1024:6.1f} KB  {path}')


if __name__ == '__main__':
    main()
