"""
生成启动图标 —— 参考图样式：整张日历卡片铺满图标。

设计：
  · 图标本身就是一张大圆角日历页，铺满整个图标，不再套一层深蓝底框
  · 顶部天蓝渐变标题条，白色粗体字「倒数日」
  · 下方白色区域带很淡的日历网格线，中央大号黑色日期「11.16」
  · 图标的圆角由启动器遮罩 / 本脚本的圆角蒙版提供

输出：
  1. mipmap-{mdpi..xxxhdpi}/ic_launcher*.png   （API 23-25 回退）
  2. drawable/ic_launcher_foreground.png / ic_launcher_monochrome.png （自适应图标前景）
  3. docs/icon-preview/icon-512.png / icon-512-round.png / icon-preview-adaptive.png 预览

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

# 与参考图一致的配色
CARD = (250, 250, 250)        # 日历页白
CARD_BOTTOM = (246, 246, 248) # 底部略冷一点的白
GRID = (242, 242, 242)        # 很淡的网格线
INK = (24, 24, 26)            # 大数字近黑
BAND_TOP = (40, 176, 248)     # #28B0F8 标题条顶部亮天蓝
BAND_BOTTOM = (39, 150, 224)  # #2796E0 标题条底部

BAND_TEXT = "倒数日"
NUM_TEXT = "11.16"

SS = 4
# 卡片圆角占整张图的比例（参考图的圆角很大）
CORNER_RATIO = 0.30
# 标题条高度，以及上下两行文字的字号（都按卡片宽度的比例；中文与数字分别用不同字体，
# 让「倒数日」和「11.16」占据相近的宽度和视觉高度）
BAND_RATIO = 0.38
BAND_TEXT_RATIO = 0.215
NUM_TEXT_RATIO = 0.27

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
        [
            r'C:\Windows\Fonts\msyhbd.ttc',
            r'C:\Windows\Fonts\Noto Sans SC Bold (TrueType).otf',
            r'C:\Windows\Fonts\simhei.ttf',
            r'C:\Windows\Fonts\arialbd.ttf',
        ]
        if chinese else
        [
            r'C:\Windows\Fonts\arialbd.ttf',
            r'C:\Windows\Fonts\segoeuib.ttf',
            r'C:\Windows\Fonts\msyhbd.ttc',
        ]
    )
    for c in candidates:
        if os.path.exists(c):
            try:
                return ImageFont.truetype(c, max(1, int(round(size))))
            except Exception:
                pass
    return ImageFont.load_default()


def draw_text_centered(layer, text, font, cx, cy, fill, x_scale=1.0, cutout=False):
    """按实际墨迹（ink bbox）把文字精确居中绘制到 (cx, cy)。

    cutout=True 时把文字从图层中挖成透明（单色主题图标用）。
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
    alpha = tmp.crop(ink)
    if abs(x_scale - 1.0) > 1e-3:
        new_w = max(1, int(round(ink_w * x_scale)))
        alpha = alpha.resize((new_w, ink_h), Image.LANCZOS)
        ink_w = new_w
    x = int(round(cx - ink_w / 2))
    y = int(round(cy - ink_h / 2))
    if cutout:
        # 挖空：把 alpha 区域从 layer 的 alpha 通道里减掉
        box = (x, y, x + ink_w, y + ink_h)
        region = layer.crop(box)
        r_alpha = region.getchannel('A')
        out_alpha = Image.new('L', (ink_w, ink_h), 0)
        # out = r_alpha * (1 - cut/255)
        rp = r_alpha.load()
        cp = alpha.load()
        op = out_alpha.load()
        for yy in range(ink_h):
            for xx in range(ink_w):
                op[xx, yy] = rp[xx, yy] * (255 - cp[xx, yy]) // 255
        region.putalpha(out_alpha)
        layer.paste(region, (x, y))
    else:
        ink_layer = Image.new('RGBA', (ink_w, ink_h), fill[:3] + (0,))
        ink_layer.putalpha(alpha)
        layer.alpha_composite(ink_layer, (x, y))


def draw_calendar_content(layer, S, left, top, width, mono=False):
    """在 layer 的 [left, top, left+width] 方形区域内画日历内容。

    layer 尺寸为 S×S；方形区域之外的像素也会被铺满同色内容（作为自适应图标出血）。
    坐标都按 width（日历宽度）的比例计算。
    """
    w = width

    def X(v):
        return left + v * w

    def Y(v):
        return top + v * w

    band_h = w * BAND_RATIO
    band_b = top + band_h

    if mono:
        # 主题图标：整块实心剪影，文字挖空（让系统自己裁切形状和染色）
        layer.paste((0, 0, 0, 255), (0, 0, S, S))
        band_font = find_font(w * BAND_TEXT_RATIO, chinese=True)
        num_font = find_font(w * NUM_TEXT_RATIO)
        draw_text_centered(
            layer, BAND_TEXT, band_font,
            left + w / 2, top + band_h / 2 + w * 0.004,
            (0, 0, 0, 255), cutout=True
        )
        draw_text_centered(
            layer, NUM_TEXT, num_font,
            left + w / 2, band_b + (w - band_h) / 2 - w * 0.04,
            (0, 0, 0, 255), x_scale=1.08, cutout=True
        )
        return

    d = ImageDraw.Draw(layer)

    # 1) 白色底铺满整个画布（含卡片外出血区域）
    layer.paste(CARD + (255,), (0, 0, S, S))

    # 2) 标题条以上的出血区域也填天蓝，保证自适应图标四周被裁时颜色连续
    d.rectangle([0, 0, S, max(0, int(top))], fill=BAND_TOP + (255,))

    # 3) 标题条：按可见区域的 [top, band_b] 做竖向渐变
    y0 = max(0, int(round(top)))
    y1 = max(y0 + 1, int(round(band_b)))
    for yy in range(y0, min(S, y1)):
        t = (yy - top) / max(1.0, band_h)
        t = min(1.0, max(0.0, t))
        d.line([(0, yy), (S, yy)], fill=lerp(BAND_TOP, BAND_BOTTOM, t) + (255,))

    # 4) 很淡的网格线：按 72 单位可视区排布，并向外延伸到出血区保持连续
    step = w * 0.088
    line_w = max(1, int(round(w * 0.0045)))
    # 竖线：从白色区域顶部画到底边（含左右出血）
    gx = left + step
    while gx < S:
        if gx >= 0:
            d.line([(gx, band_b), (gx, S)], fill=GRID + (255,), width=line_w)
        gx += step
    gx = left - step
    while gx > 0:
        d.line([(gx, band_b), (gx, S)], fill=GRID + (255,), width=line_w)
        gx -= step
    # 横线：从标题条下沿往下排（含底部出血）
    gy = band_b + step
    while gy < S:
        d.line([(0, gy), (S, gy)], fill=GRID + (255,), width=line_w)
        gy += step

    # 5) 标题条白字（「倒数日」）
    band_font = find_font(w * BAND_TEXT_RATIO, chinese=True)
    draw_text_centered(
        layer, BAND_TEXT, band_font,
        left + w / 2, top + band_h / 2 + w * 0.004,
        (255, 255, 255, 255)
    )

    # 6) 大日期「11.16」：白色区域视觉居中，略偏上
    num_font = find_font(w * NUM_TEXT_RATIO)
    draw_text_centered(
        layer, NUM_TEXT, num_font,
        left + w / 2, band_b + (w - band_h) / 2 - w * 0.04,
        INK + (255,), x_scale=1.08
    )


def rounded_mask(S, radius_ratio=CORNER_RATIO):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, S - 1, S - 1], radius=int(S * radius_ratio), fill=255
    )
    return mask


def circle_mask(S):
    mask = Image.new('L', (S, S), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, S - 1, S - 1], fill=255)
    return mask


def draw_full_icon(size, shape='squircle'):
    """API 23-25 回退图标：整张日历卡片铺满，圆角方形或圆形裁剪。"""
    S = size * SS
    content = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    draw_calendar_content(content, S, 0.0, 0.0, float(S))
    mask = rounded_mask(S) if shape == 'squircle' else circle_mask(S)
    out = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    out.paste(content, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)


# 自适应图标：画布 108 单位，系统可视区为居中 72 单位
ADAPTIVE_CANVAS = 108.0
ADAPTIVE_VISIBLE = 72.0
ADAPTIVE_LEFT = (ADAPTIVE_CANVAS - ADAPTIVE_VISIBLE) / 2.0


def make_foreground(S=432):
    """自适应图标前景：整张日历卡片铺满 72dp 可视区，并延伸到 108dp 出血区。"""
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / ADAPTIVE_CANVAS
    draw_calendar_content(
        layer, S,
        ADAPTIVE_LEFT * k, ADAPTIVE_LEFT * k, ADAPTIVE_VISIBLE * k
    )
    return layer


def make_monochrome(S=432):
    layer = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    k = S / ADAPTIVE_CANVAS
    draw_calendar_content(
        layer, S,
        ADAPTIVE_LEFT * k, ADAPTIVE_LEFT * k, ADAPTIVE_VISIBLE * k, mono=True
    )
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

    # 自适应图标实际效果预览：108dp 画布铺白底 + 前景，按 72dp 可视区裁出，
    # 再套上桌面启动器的圆角方形遮罩
    full = Image.new('RGBA', (512, 512), CARD + (255,))
    full.alpha_composite(make_foreground(512))
    visible = int(round(512 * ADAPTIVE_VISIBLE / ADAPTIVE_CANVAS))
    off = (512 - visible) // 2
    cropped = full.crop((off, off, off + visible, off + visible))
    mask = rounded_mask(visible)
    out = Image.new('RGBA', (512, 512), (0, 0, 0, 0))
    out.paste(cropped.resize((512, 512), Image.LANCZOS), (0, 0),
              mask.resize((512, 512), Image.LANCZOS))
    fgp = os.path.join(preview_dir, 'icon-preview-adaptive.png')
    out.save(fgp, 'PNG', optimize=True)
    made.append((os.path.relpath(fgp, ROOT), 512))

    # 兼容旧预览文件名
    pf_legacy = os.path.join(preview_dir, 'foreground-432.png')
    make_foreground().save(pf_legacy, 'PNG', optimize=True)

    print('生成完成：')
    for path, size in made:
        full_path = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full_path) / 1024:6.1f} KB  {path}')


if __name__ == '__main__':
    main()
