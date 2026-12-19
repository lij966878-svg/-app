"""
生成启动图标 —— 参考图样式：深蓝底 + 圆角日历卡片 + 天蓝标题条 + 黑字大日期。

设计（对齐用户提供的参考图）：
  · 背景：深蓝灰纯色 #396293
  · 卡片：白色大圆角日历页（圆角约 1/4 宽），居中，带一点柔和投影
  · 顶部天蓝渐变标题条，白色粗体字「5」
  · 下方白色区域带很淡的日历网格线，中央大号黑色数字「21」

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

# 与参考图一致的配色
BG = (57, 98, 147)            # #396293 深蓝灰背景
CARD = (250, 250, 250)        # 日历页白
GRID = (243, 243, 243)        # 很淡的网格线
INK = (24, 24, 26)            # 大数字近黑
BAND_TOP = (40, 176, 248)     # #28B0F8 标题条顶部亮天蓝
BAND_BOTTOM = (39, 150, 224)  # #2796E0 标题条底部
SHADOW = (12, 34, 66)

BAND_TEXT = "5"
NUM_TEXT = "21"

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
    # 参考图的数字是宽一些的粗无衬线体（Arial Bold 一类的 2 / 1 带底脚）
    candidates = [
        r'C:\Windows\Fonts\arialbd.ttf',
        r'C:\Windows\Fonts\segoeuib.ttf',
        r'C:\Windows\Fonts\msyhbd.ttc',
        r'C:\Windows\Fonts\simhei.ttf',
    ]
    for c in candidates:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, max(1, int(round(size))))
            except Exception:
                pass
    return ImageFont.load_default()


def draw_text_centered(layer, text, font, cx, cy, fill, x_scale=1.0):
    """按实际墨迹（ink bbox）把文字精确居中绘制到 (cx, cy)。

    x_scale > 1 时只做水平拉伸（参考图的日期数字比 Arial 更宽一些）。
    """
    probe = Image.new('L', (10, 10), 0)
    pd = ImageDraw.Draw(probe)
    b = pd.textbbox((0, 0), text, font=font)
    tw, th = max(1, b[2] - b[0]), max(1, b[3] - b[1])
    tmp = Image.new('L', (tw + 8, th + 8), 0)
    ImageDraw.Draw(tmp).text((4 - b[0], 4 - b[1]), text, font=font, fill=255)
    ink = tmp.getbbox()
    if ink is None:
        return
    ink_w, ink_h = ink[2] - ink[0], ink[3] - ink[1]
    ink_layer = Image.new('RGBA', (ink_w, ink_h), fill[:3] + (0,))
    alpha = tmp.crop(ink)
    ink_layer.putalpha(alpha)
    if abs(x_scale - 1.0) > 1e-3:
        new_w = max(1, int(round(ink_w * x_scale)))
        ink_layer = ink_layer.resize((new_w, ink_h), Image.LANCZOS)
        ink_w = new_w
    layer.alpha_composite(
        ink_layer,
        (int(round(cx - ink_w / 2)), int(round(cy - ink_h / 2)))
    )


def draw_card(layer, S, k, card_w, mono=False):
    """在透明图层 layer 上绘制卡片，card_w 为卡片边长（108 视口单位），k 为 1 单位像素数。

    卡片居中于 (54, 54)。band 高度约为卡片边长 31%，圆角约 25%。
    """
    cx = S / 2
    cy = S / 2
    half = card_w / 2.0

    def X(v):
        return (v - 54) * k + cx

    def Y(v):
        return (v - 54) * k + cy

    card_l, card_r = 54 - half, 54 + half
    card_t, card_b = 54 - half, 54 + half
    # 参考图的卡片相当圆润：圆角约占卡片边长的 30%
    radius = card_w * 0.30
    band_h = card_w * 0.31
    band_b = card_t + band_h

    box = [X(card_l), Y(card_t), X(card_r), Y(card_b)]
    rad = radius * k

    band_font = find_font(band_h * 0.64 * k, chinese=False)
    num_font = find_font(card_w * 0.57 * k, chinese=False)

    if mono:
        # 主题图标：圆角卡片剪影，文字镂空
        d = ImageDraw.Draw(layer)
        d.rounded_rectangle(box, radius=int(rad), fill=(0, 0, 0, 255))
        b = d.textbbox((0, 0), BAND_TEXT, font=band_font)
        tw, th = b[2] - b[0], b[3] - b[1]
        d.text(
            (X(54) - tw / 2 - b[0], Y(card_t + band_h / 2) - th / 2 - b[1]),
            BAND_TEXT, font=band_font, fill=(0, 0, 0, 0)
        )
        b = d.textbbox((0, 0), NUM_TEXT, font=num_font)
        tw, th = b[2] - b[0], b[3] - b[1]
        d.text(
            (X(54) - tw / 2 - b[0], Y((band_b + card_b) / 2 - card_w * 0.04) - th / 2 - b[1]),
            NUM_TEXT, font=num_font, fill=(0, 0, 0, 0)
        )
        return

    # 卡片内容先画在独立图层上，最后统一用圆角矩形裁切
    content = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    cd = ImageDraw.Draw(content)

    # 白色底
    cd.rounded_rectangle(box, radius=int(rad), fill=CARD + (255,))

    # 淡网格线（仅白色区域，之后会被卡片圆角裁掉多余部分）
    step = card_w * 0.088
    gx = card_l + step
    while gx < card_r - step * 0.5:
        cd.line([(X(gx), Y(band_b)), (X(gx), Y(card_b))], fill=GRID + (255,), width=max(1, int(round(k * 0.35))))
        gx += step
    gy = band_b + step
    while gy < card_b - step * 0.5:
        cd.line([(X(card_l), Y(gy)), (X(card_r), Y(gy))], fill=GRID + (255,), width=max(1, int(round(k * 0.35))))
        gy += step

    # 顶部标题条：天蓝竖向渐变；上方两角与卡片同圆角，下边平直
    band_mask = Image.new('L', (S, S), 0)
    bm = ImageDraw.Draw(band_mask)
    bm.rounded_rectangle([X(card_l), Y(card_t), X(card_r), Y(card_t + 2 * radius)],
                         radius=int(rad), fill=255)
    bm.rectangle([X(card_l), Y(card_t + radius), X(card_r), Y(band_b)], fill=255)
    band_grad = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    bgd = ImageDraw.Draw(band_grad)
    y0, y1 = int(Y(card_t)), int(Y(band_b))
    for yy in range(max(0, y0), min(S, y1 + 1)):
        t = (yy - y0) / max(1, y1 - y0)
        bgd.line([(0, yy), (S, yy)], fill=lerp(BAND_TOP, BAND_BOTTOM, t) + (255,))
    band_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    band_layer.paste(band_grad, (0, 0), band_mask)
    content.alpha_composite(band_layer)

    # 用卡片圆角形状裁切内容
    card_mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(card_mask).rounded_rectangle(box, radius=int(rad), fill=255)
    clipped = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    clipped.paste(content, (0, 0), card_mask)

    # 柔和投影（落在背景上）
    shadow = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle(
        [box[0], box[1] + 2.0 * k, box[2], box[3] + 2.0 * k],
        radius=int(rad), fill=SHADOW + (86,)
    )
    shadow = shadow.filter(ImageFilter.GaussianBlur(radius=2.4 * k))
    layer.alpha_composite(shadow)
    layer.alpha_composite(clipped)

    # 标题条白字（「5」）与大数字（「21」）：按墨迹精确居中
    draw_text_centered(
        layer, BAND_TEXT, band_font,
        X(54), Y(card_t + band_h / 2 + card_w * 0.004),
        (255, 255, 255, 255)
    )
    draw_text_centered(
        layer, NUM_TEXT, num_font,
        X(54), Y((band_b + card_b) / 2 - card_w * 0.04),
        INK + (255,), x_scale=1.15
    )


def squircle_mask(S, radius_ratio=0.235):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * radius_ratio), fill=255)
    return mask


def circle_mask(S):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, S - 1, S - 1], fill=255)
    return mask


def draw_full_icon(size, shape='squircle'):
    """API 23-25 回退图标：深蓝底 + 圆角/圆形裁剪，卡片占宽约 82%（与参考图比例一致）。"""
    S = size * SS
    bg = Image.new('RGBA', (S, S), BG + (255,))
    card_layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / 108.0
    # 圆形图标略缩一点卡片，避免圆角被圆边裁掉
    # 参考图里卡片约占图标宽 2/3，四周留出深蓝底
    card_w = 72.0 if shape == 'squircle' else 66.0
    draw_card(card_layer, S, k, card_w)
    bg.alpha_composite(card_layer)
    mask = squircle_mask(S) if shape == 'squircle' else circle_mask(S)
    out = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    out.paste(bg, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)


def make_foreground(S=432):
    """自适应图标前景：透明画布，卡片宽 48dp（72dp 可视区内约 2/3，四周露出深蓝底）。"""
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / 108.0
    draw_card(layer, S, k, 48.0)
    return layer


def make_monochrome(S=432):
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / 108.0
    draw_card(layer, S, k, 48.0, mono=True)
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

    # 兼容旧预览文件名
    pf_legacy = os.path.join(ROOT, 'docs', 'icon-preview', 'foreground-432.png')
    if os.path.isdir(os.path.dirname(pf_legacy)):
        make_foreground().save(pf_legacy, 'PNG', optimize=True)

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

    # 自适应图标实际效果预览：108dp 画布铺深蓝背景 + 前景，再按启动器可视区
    # （中央 72dp）裁出并套圆角方形遮罩
    full = Image.new('RGBA', (512, 512), BG + (255,))
    full.alpha_composite(make_foreground(512))
    visible = int(512 * 72 / 108)
    crop_off = (512 - visible) // 2
    cropped = full.crop((crop_off, crop_off, crop_off + visible, crop_off + visible))
    mask = squircle_mask(visible)
    out = Image.new('RGBA', (512, 512), (0, 0, 0, 0))
    out.paste(cropped.resize((512, 512), Image.LANCZOS), (0, 0), mask.resize((512, 512), Image.LANCZOS))
    fgp = os.path.join(preview_dir, 'icon-preview-adaptive.png')
    out.save(fgp, 'PNG', optimize=True)
    made.append((os.path.relpath(fgp, ROOT), 512))

    print('生成完成：')
    for path, size in made:
        full = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full) / 1024:6.1f} KB  {path}')


if __name__ == '__main__':
    main()
