"""
生成启动图标 —— 保留「5月 + 21」日历页形式，但更圆润、松弛。

设计：
  · 蓝色渐变背景 + 左上柔光、右下深色过渡
  · 一张大圆角白色日历页（微微倾斜 -4°，带柔和投影）
  · 顶部悬浮的蓝色圆角标签写「5月」
  · 页面中央大号数字「21」，不再画网格线、不再切直角

输出：
  1. mipmap-{mdpi..xxxhdpi}/ic_launcher*.png   （API 23-25 回退）
  2. drawable/ic_launcher_foreground.png / ic_launcher_monochrome.png （自适应图标前景）
  3. docs/icon-preview/icon-512.png / icon-512-round.png / icon-preview-adaptive.png 预览

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

# 背景：柔和的蓝（左上浅、右下深）
BG_TOP = (95, 169, 248)
BG_BOTTOM = (36, 100, 214)
BG_GLOW = (255, 255, 255)
BG_DEEP = (20, 70, 168)

CARD_TOP = (255, 255, 255)
CARD_BOTTOM = (238, 246, 255)
CARD_SHADOW = (14, 48, 112)
BAND_TOP = (76, 151, 245)
BAND_BOTTOM = (44, 116, 222)
INK = (30, 48, 80)
INK_SOFT = (104, 120, 146)

SS = 4
TILT = -4.0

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
                return ImageFont.truetype(c, max(1, int(size)))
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
    """在 layer 上画 108 视口的圆角日历页；k 为 1 视口单位对应的像素数。

    卡片坐标围绕画布中心 (54,54) 设计，旋转后仍在中心。
    """
    def X(v):
        return (v - 54) * k + S / 2

    def Y(v):
        return (v - 54) * k + S / 2

    # 卡片：宽 44、高 51，圆角 16（约 1/3 宽度，圆润）
    card_l, card_r, card_t, card_b = 32.0, 76.0, 28.5, 79.5
    radius = 16.0
    box = [X(card_l), Y(card_t), X(card_r), Y(card_b)]
    rad = radius * k

    # 顶部「5月」胶囊标签：比卡片窄一圈，浮在卡片上方
    band_l, band_r, band_t, band_b = 36.5, 71.5, 32.0, 46.5
    band_box = [X(band_l), Y(band_t), X(band_r), Y(band_b)]
    band_rad = (band_b - band_t) / 2 * k

    # 数字「21」
    num_font = find_font(27.5 * k, chinese=False)
    num_text = "21"
    num_bbox = None if mono else ImageDraw.Draw(layer).textbbox((0, 0), num_text, font=num_font)
    num_cy = (band_b + card_b) / 2 + 2.0
    cn_font = find_font(10.5 * k, chinese=True)
    band_text = "5月"

    if mono:
        d = ImageDraw.Draw(layer)
        # 剪影：卡片 + 标签 + 数字全部占位；「5月」「21」用透明挖空
        d.rounded_rectangle(box, radius=int(rad), fill=(0, 0, 0, 255))
        d.rounded_rectangle(band_box, radius=int(band_rad), fill=(0, 0, 0, 255))
        # 挖空标签文字
        b = d.textbbox((0, 0), band_text, font=cn_font)
        tw, th = b[2] - b[0], b[3] - b[1]
        d.text(
            (X((band_l + band_r) / 2) - tw / 2 - b[0],
             Y((band_t + band_b) / 2) - th / 2 - b[1]),
            band_text, font=cn_font, fill=(0, 0, 0, 0)
        )
        # 挖空数字
        b = d.textbbox((0, 0), num_text, font=num_font)
        tw, th = b[2] - b[0], b[3] - b[1]
        d.text(
            (X(54) - tw / 2 - b[0], Y(num_cy) - th / 2 - b[1]),
            num_text, font=num_font, fill=(0, 0, 0, 0)
        )
        return

    # 柔和投影
    shadow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [box[0], box[1] + 2.8 * k, box[2], box[3] + 2.8 * k],
        radius=int(rad), fill=CARD_SHADOW + (92,)
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=2.6 * k))
    layer.alpha_composite(shadow)

    # 白色圆角卡片（竖向柔和渐变）
    layer.alpha_composite(gradient_card(S, box, rad, CARD_TOP, CARD_BOTTOM))

    # 胶囊标签「5月」：蓝渐变 + 柔和阴影
    band_shadow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(band_shadow).rounded_rectangle(
        [band_box[0], band_box[1] + 1.4 * k, band_box[2], band_box[3] + 1.4 * k],
        radius=int(band_rad), fill=(20, 64, 150, 70)
    )
    band_shadow = band_shadow.filter(ImageFilter.GaussianBlur(radius=1.4 * k))
    layer.alpha_composite(band_shadow)
    layer.alpha_composite(gradient_card(S, band_box, band_rad, BAND_TOP, BAND_BOTTOM))

    d = ImageDraw.Draw(layer)
    # 「5月」白字居中
    b = d.textbbox((0, 0), band_text, font=cn_font)
    tw, th = b[2] - b[0], b[3] - b[1]
    d.text(
        (X((band_l + band_r) / 2) - tw / 2 - b[0],
         Y((band_t + band_b) / 2) - th / 2 - b[1]),
        band_text, font=cn_font, fill=(255, 255, 255, 255)
    )

    # 大数字「21」居中（略偏下，给标签留呼吸）
    if num_bbox is not None:
        tw, th = num_bbox[2] - num_bbox[0], num_bbox[3] - num_bbox[1]
        d.text(
            (X(54) - tw / 2 - num_bbox[0], Y(num_cy) - th / 2 - num_bbox[1]),
            num_text, font=num_font, fill=INK + (255,)
        )

    # 底部一条很淡的圆弧高光，软化卡片下沿
    d.arc(
        [X(card_l + 8), Y(card_b - 16), X(card_r - 8), Y(card_b + 2)],
        start=18, end=162, fill=(255, 255, 255, 90), width=max(1, int(k * 1.6))
    )


def paint_background(S):
    img = vertical_gradient(S, BG_TOP, BG_BOTTOM)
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


def rotate_layer(layer, S):
    return layer.rotate(TILT, resample=Image.BICUBIC, center=(S / 2, S / 2))


def draw_full_icon(size, shape='squircle'):
    """API 23-25 回退图标：带背景的完整圆角/圆形图标（内容放大一点）。"""
    S = size * SS
    bg = paint_background(S)
    card_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = (S / 108.0) * 1.18
    draw_card(card_layer, S, k)
    card_layer = rotate_layer(card_layer, S)
    bg.alpha_composite(card_layer)
    mask = squircle_mask(S) if shape == 'squircle' else circle_mask(S)
    out = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)


def make_foreground(S=432):
    """自适应图标前景：透明画布；卡片在 66dp 安全区内，柔光延伸在外圈。"""
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    soft_circle(layer, S * 0.16, S * 0.12, S * 0.60, BG_GLOW, 58)
    soft_circle(layer, S * 0.90, S * 0.95, S * 0.62, BG_DEEP, 66)
    card_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / 108.0
    draw_card(card_layer, S, k)
    card_layer = rotate_layer(card_layer, S)
    layer.alpha_composite(card_layer)
    return layer


def make_monochrome(S=432):
    card_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / 108.0
    draw_card(card_layer, S, k, mono=True)
    card_layer = rotate_layer(card_layer, S)
    return card_layer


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
