"""
生成启动图标 —— 柔和圆角日历页（更润滑、不板正的版本）。

设计：
  · 蓝色斜向渐变背景 + 两团柔和光斑
  · 一张大圆角白色日历页（带柔和投影），顶部两颗圆润的装订扣
  · 页面中央大号数字「7」+ 小号「天」，不画网格线、不切直角

输出：
  1. mipmap-{mdpi..xxxhdpi}/ic_launcher*.png   （API 23-25 回退）
  2. drawable/ic_launcher_foreground.png / ic_launcher_monochrome.png （自适应图标前景）
  3. docs/icon-preview/icon-512.png / icon-512-round.png 预览

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

# 背景：柔和的蓝（左上浅、右下深）
BG_TOP = (92, 168, 247)
BG_BOTTOM = (38, 101, 212)
BG_GLOW = (255, 255, 255)
BG_DEEP = (22, 74, 176)

CARD_TOP = (255, 255, 255)
CARD_BOTTOM = (240, 247, 255)
CARD_SHADOW = (16, 52, 118)
INK = (27, 41, 64)
INK_SOFT = (96, 112, 136)
PIN = (48, 125, 230)
PIN_HIGHLIGHT = (255, 255, 255)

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


def vertical_gradient(size, top, bottom):
    img = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for y in range(size):
        c = lerp(top, bottom, y / max(1, size - 1))
        d.line([(0, y), (size, y)], fill=c + (255,))
    return img


def find_font(size, chinese=False):
    candidates = (
        [r'C:\Windows\Fonts\msyhbd.ttc', r'C:\Windows\Fonts\simhei.ttf', r'C:\Windows\Fonts\arialbd.ttf']
        if chinese else
        [r'C:\Windows\Fonts\segoeuib.ttf', r'C:\Windows\Fonts\seguisb.ttf', r'C:\Windows\Fonts\arialbd.ttf']
    )
    for c in candidates:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, size)
            except Exception:
                pass
    return ImageFont.load_default()


def soft_circle(img, cx, cy, radius, color, max_alpha):
    """在 RGBA 画布上叠一团边缘柔和的圆形光斑。"""
    size = img.size[0]
    mask = Image.new('L', (size, size), 0)
    md = ImageDraw.Draw(mask)
    steps = 72
    for i in range(steps, 0, -1):
        rr = radius * i / steps
        t = 1.0 - (i - 1) / steps
        a = int(max_alpha * (t ** 2.2))
        if a <= 0:
            continue
        md.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=a)
    overlay = Image.new('RGBA', (size, size), color + (255,))
    layer = Image.new('RGBA', (size, size), (0, 0, 0, 0))
    layer.paste(overlay, (0, 0), mask)
    img.alpha_composite(layer)


def gradient_card(layer_size, box, radius, top, bottom):
    grad = vertical_gradient(layer_size, top, bottom)
    mask = Image.new('L', (layer_size, layer_size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(box, radius=int(radius), fill=255)
    layer = Image.new('RGBA', (layer_size, layer_size), (0, 0, 0, 0))
    layer.paste(grad, (0, 0), mask)
    return layer


def draw_card(layer, S, k, mono=False):
    """在 layer 上画 108 视口的圆角日历页；k 为 1 视口单位对应的像素数。"""
    def X(v):
        return (v - 54) * k + S / 2

    def Y(v):
        return (v - 54) * k + S / 2

    card_l, card_r, card_t, card_b = 27, 81, 26, 83
    radius = 17
    box = [X(card_l), Y(card_t), X(card_r), Y(card_b)]
    rad = radius * k

    pin_centers = (44.5, 63.5)
    pin_w = 5.4
    pin_top, pin_bottom = 22.5, 32.0

    if mono:
        d = ImageDraw.Draw(layer)
        # 剪影：卡片 + 装订扣不透明，数字/「天」挖空
        d.rounded_rectangle(box, radius=int(rad), fill=(0, 0, 0, 255))
        for cx in pin_centers:
            d.rounded_rectangle(
                [X(cx - pin_w / 2), Y(pin_top), X(cx + pin_w / 2), Y(pin_bottom)],
                radius=int(pin_w / 2 * k), fill=(0, 0, 0, 255)
            )
        draw_number_group(d, X, Y, k, fill=(0, 0, 0, 0))
        return

    # 柔和投影
    shadow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [box[0], box[1] + 2.6 * k, box[2], box[3] + 2.6 * k],
        radius=int(rad), fill=CARD_SHADOW + (96,)
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=2.4 * k))
    layer.alpha_composite(shadow)

    # 白色圆角卡片（竖向柔和渐变）
    layer.alpha_composite(gradient_card(S, box, rad, CARD_TOP, CARD_BOTTOM))

    d = ImageDraw.Draw(layer)
    # 顶部两颗圆润装订扣（跨在卡片上沿）
    for cx in pin_centers:
        d.rounded_rectangle(
            [X(cx - pin_w / 2), Y(pin_top), X(cx + pin_w / 2), Y(pin_bottom)],
            radius=int(pin_w / 2 * k), fill=PIN + (255,)
        )
        # 左上一点柔和高光
        d.rounded_rectangle(
            [X(cx - pin_w / 2 + 0.9), Y(pin_top + 1.0), X(cx - 0.2), Y(pin_bottom - 4.2)],
            radius=int(1.1 * k), fill=PIN_HIGHLIGHT + (62,)
        )

    # 大号日期数字 + 小号「天」
    draw_number_group(d, X, Y, k, fill=INK)


def draw_number_group(d, X, Y, k, fill):
    """数字「7」+ 小号「天」，整体在卡片内居中偏下，底部对齐。"""
    num_font = find_font(max(1, int(40 * k)), chinese=False)
    cn_font = find_font(max(1, int(16 * k)), chinese=True)
    num_text, cn_text = "7", "天"

    if fill == (0, 0, 0, 0):
        # 单色图标：挖空数字，用 alpha=0 直接覆盖
        num_fill = (0, 0, 0, 0)
        cn_fill = (0, 0, 0, 0)
    else:
        num_fill = fill
        cn_fill = INK_SOFT

    bbox_n = d.textbbox((0, 0), num_text, font=num_font)
    bbox_c = d.textbbox((0, 0), cn_text, font=cn_font)
    w_n = bbox_n[2] - bbox_n[0]
    w_c = bbox_c[2] - bbox_c[0]
    gap = 2.4 * k
    total = w_n + gap + w_c
    x0 = X(53.5) - total / 2
    baseline_bottom = Y(67.5)

    d.text((x0 - bbox_n[0], baseline_bottom - bbox_n[3]), num_text, font=num_font, fill=num_fill)
    d.text(
        (x0 + w_n + gap - bbox_c[0], baseline_bottom - bbox_c[3] - 1.0 * k),
        cn_text, font=cn_font, fill=cn_fill
    )


def paint_background(S):
    img = vertical_gradient(S, BG_TOP, BG_BOTTOM)
    # 左上柔光 + 右下深色，让背景有体积感
    soft_circle(img, S * 0.16, S * 0.12, S * 0.60, BG_GLOW, 62)
    soft_circle(img, S * 0.90, S * 0.95, S * 0.62, BG_DEEP, 72)
    return img


def squircle_mask(S, radius_ratio=0.235):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * radius_ratio), fill=255)
    return mask


def circle_mask(S):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, S - 1, S - 1], fill=255)
    return mask


def draw_full_icon(size, shape='squircle'):
    """API 23-25 回退图标：带背景的完整圆角/圆形图标（内容放大一点）。"""
    S = size * SS
    bg = paint_background(S)
    card_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = (S / 108.0) * 1.22
    # 先把柔光画到背景后的透明层里（保持整体层次）
    draw_card(card_layer, S, k)
    # 将柔光与卡片合成（卡片在光斑之上）
    bg.alpha_composite(card_layer)
    mask = squircle_mask(S) if shape == 'squircle' else circle_mask(S)
    out = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)


def make_foreground(S=432):
    """自适应图标前景：透明画布，卡片在 66dp 安全区内，柔光斑延伸在外圈。"""
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    soft_circle(layer, S * 0.16, S * 0.12, S * 0.60, BG_GLOW, 58)
    soft_circle(layer, S * 0.90, S * 0.95, S * 0.62, BG_DEEP, 66)
    draw_card(layer, S, S / 108.0)
    return layer


def make_monochrome(S=432):
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    draw_card(layer, S, S / 108.0, mono=True)
    return layer


def main():
    made = []
    for folder, size in DENSITIES.items():
        out_dir = os.path.join(RES, folder)
        os.makedirs(out_dir, exist_ok=True)
        sq = draw_full_icon(size, 'squircle')
        p = os.path.join(out_dir, 'ic_launcher.png')
        sq.save(p, 'PNG', optimize=True)
        made.append((os.path.relpath(p, ROOT), size))

        rd = draw_full_icon(size, 'circle')
        p2 = os.path.join(out_dir, 'ic_launcher_round.png')
        rd.save(p2, 'PNG', optimize=True)
        made.append((os.path.relpath(p2, ROOT), size))

    pf = os.path.join(RES, 'drawable', 'ic_launcher_foreground.png')
    make_foreground().save(pf, 'PNG', optimize=True)
    made.append((os.path.relpath(pf, ROOT), 432))

    pm = os.path.join(RES, 'drawable', 'ic_launcher_monochrome.png')
    make_monochrome().save(pm, 'PNG', optimize=True)
    made.append((os.path.relpath(pm, ROOT), 432))

    preview_dir = os.path.join(ROOT, 'docs', 'icon-preview')
    os.makedirs(preview_dir, exist_ok=True)
    big = draw_full_icon(512, 'squircle')
    pb = os.path.join(preview_dir, 'icon-512.png')
    big.save(pb, 'PNG', optimize=True)
    made.append((os.path.relpath(pb, ROOT), 512))

    big_r = draw_full_icon(512, 'circle')
    pbr = os.path.join(preview_dir, 'icon-512-round.png')
    big_r.save(pbr, 'PNG', optimize=True)
    made.append((os.path.relpath(pbr, ROOT), 512))

    # 给自适应图标用的前景大预览（叠在蓝底上，方便在电脑上直接看效果）
    fg_preview = paint_background(512)
    fg_preview.alpha_composite(make_foreground(512))
    mask = squircle_mask(512)
    fgp = os.path.join(preview_dir, 'icon-preview-adaptive.png')
    out = Image.new('RGBA', (512, 512), (0, 0, 0, 0))
    out.paste(fg_preview, (0, 0), mask)
    out.save(fgp, 'PNG', optimize=True)
    made.append((os.path.relpath(fgp, ROOT), 512))

    print('生成完成：')
    for path, size in made:
        full = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full) / 1024:6.1f} KB  {path}')


if __name__ == '__main__':
    main()
