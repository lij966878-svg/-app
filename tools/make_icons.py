"""
生成启动图标 —— 日历卡片样式（顶部蓝色条写「5月」，下面大白字「21」）

输出：
  1. mipmap-{mdpi..xxxhdpi}/ic_launcher*.png   （API 23-25 回退）
  2. drawable/ic_launcher_foreground.png / ic_launcher_monochrome.png （自适应图标前景）
  3. docs/icon-preview/icon-512.png 预览

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

BLUE = (52, 133, 228)        # #3485E4
BLUE_DEEP = (42, 110, 200)
WHITE = (255, 255, 255)
DARK = (51, 51, 51)
GRID = (232, 232, 232)

SS = 4

DENSITIES = {
    'mipmap-mdpi': 48,
    'mipmap-hdpi': 72,
    'mipmap-xhdpi': 96,
    'mipmap-xxhdpi': 144,
    'mipmap-xxxhdpi': 192,
}


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def find_font(size, chinese=False):
    candidates = (
        [r'C:\Windows\Fonts\msyhbd.ttc', r'C:\Windows\Fonts\simhei.ttf', r'C:\Windows\Fonts\arialbd.ttf']
        if chinese else
        [r'C:\Windows\Fonts\arialbd.ttf', r'C:\Windows\Fonts\segoeuib.ttf']
    )
    for c in candidates:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, size)
            except Exception:
                pass
    return ImageFont.load_default()


def draw_card(d, S, k, with_band=True, with_number=True, mono=False):
    """在画布上画 108 视口的日历卡片（白卡 + 蓝色顶条「5月」+ 大字「21」）"""
    def X(v): return (v - 54) * k + S / 2
    def Y(v): return (v - 54) * k + S / 2

    card_l, card_r, card_t, card_b = 24, 84, 22, 86
    band_b = 44
    radius = 10

    # 白卡
    d.rounded_rectangle([X(card_l), Y(card_t), X(card_r), Y(card_b)],
                        radius=int(radius * k), fill=WHITE)
    # 淡网格线
    if not mono:
        step = 13
        x = card_l + step
        while x < card_r:
            d.line([(X(x), Y(band_b)), (X(x), Y(card_b - 2))], fill=GRID, width=max(1, int(k * 0.25)))
            x += step
        y = band_b + step
        while y < card_b:
            d.line([(X(card_l + 2), Y(y)), (X(card_r - 2), Y(y))], fill=GRID, width=max(1, int(k * 0.25)))
            y += step

    # 顶部蓝色条（仅上方两角圆）
    if with_band:
        d.rounded_rectangle([X(card_l), Y(card_t), X(card_r), Y(band_b)],
                            radius=int(radius * k), fill=BLUE)
        d.rectangle([X(card_l), Y(band_b - radius), X(card_r), Y(band_b)], fill=BLUE)

    if mono:
        # 主题图标：白色底 + 黑色剪影
        d.rounded_rectangle([X(card_l), Y(card_t), X(card_r), Y(card_b)],
                            radius=int(radius * k), fill=(0, 0, 0, 255))
        # 数字 21 镂空
        font = find_font(int(34 * k))
        bbox = d.textbbox((0, 0), "21", font=font)
        tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
        d.text((X(54) - tw / 2, Y(66) - th / 2 - bbox[1]), "21", font=font, fill=WHITE)
        # 顶部条
        d.rectangle([X(card_l), Y(band_b - radius), X(card_r), Y(band_b)], fill=(0, 0, 0, 255))
        return

    # 「5月」白字（顶部条中间）
    if with_band:
        font = find_font(int(13 * k), chinese=True)
        text = "5月"
        bbox = d.textbbox((0, 0), text, font=font)
        tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
        d.text((X(54) - tw / 2, Y((card_t + band_b) / 2) - th / 2 - bbox[1]),
               text, font=font, fill=WHITE)

    # 「21」大字
    if with_number:
        font = find_font(int(34 * k))
        text = "21"
        bbox = d.textbbox((0, 0), text, font=font)
        tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
        cy = (band_b + card_b) / 2
        d.text((X(54) - tw / 2, Y(cy) - th / 2 - bbox[1]),
               text, font=font, fill=DARK)
        # 底部浅阴影条
        d.line([(X(card_l + 6), Y(card_b - 3)), (X(card_r - 6), Y(card_b - 3))],
               fill=(230, 230, 230), width=max(1, int(k * 0.8)))


def draw_icon(size, shape='squircle', scale=1.28, with_background=True):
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
    draw_card(d, S, k)
    return img.resize((size, size), Image.LANCZOS)


def main():
    made = []
    for folder, size in DENSITIES.items():
        out_dir = os.path.join(RES, folder)
        os.makedirs(out_dir, exist_ok=True)
        sq = draw_icon(size, 'squircle', 1.28)
        p = os.path.join(out_dir, 'ic_launcher.png')
        sq.save(p, 'PNG', optimize=True)
        made.append((os.path.relpath(p, ROOT), size))

        rd = draw_icon(size, 'circle', 1.28)
        p2 = os.path.join(out_dir, 'ic_launcher_round.png')
        rd.save(p2, 'PNG', optimize=True)
        made.append((os.path.relpath(p2, ROOT), size))

    # 自适应图标前景：透明底 432px，对应 108dp × 4；安全区内放卡片
    S = 432
    canvas = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(canvas)
    k = (S / 108.0) * 1.0
    draw_card(d, S, k)
    pf = os.path.join(RES, 'drawable', 'ic_launcher_foreground.png')
    canvas.save(pf, 'PNG', optimize=True)
    made.append((os.path.relpath(pf, ROOT), S))

    # 单色主题图标
    mono = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    dm = ImageDraw.Draw(mono)
    draw_card(dm, S, k, mono=True)
    pm = os.path.join(RES, 'drawable', 'ic_launcher_monochrome.png')
    mono.save(pm, 'PNG', optimize=True)
    made.append((os.path.relpath(pm, ROOT), S))

    # 预览
    preview_dir = os.path.join(ROOT, 'docs', 'icon-preview')
    os.makedirs(preview_dir, exist_ok=True)
    big = draw_icon(512, 'squircle', 1.28)
    pb = os.path.join(preview_dir, 'icon-512.png')
    big.save(pb, 'PNG', optimize=True)
    made.append((os.path.relpath(pb, ROOT), 512))
    big_r = draw_icon(512, 'circle', 1.28)
    pbr = os.path.join(preview_dir, 'icon-512-round.png')
    big_r.save(pbr, 'PNG', optimize=True)
    made.append((os.path.relpath(pbr, ROOT), 512))

    print('生成完成：')
    for path, size in made:
        full = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full) / 1024:6.1f} KB  {path}')


if __name__ == '__main__':
    main()
