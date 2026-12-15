"""
生成启动图标。

一、PNG 回退（API 23–25，不认 adaptive-icon）
二、512 高清预览（关于页 / 应用商店）
三、432 前景层预览（核对自适应图标安全区）

设计与 drawable/ic_launcher_foreground.xml 完全一致：
  · 珊瑚底（圆角方 / 圆形）
  · 米白日历卡片 + 珊瑚装订条 + 两个装订环
  · 6 个日期点，右下角一个实心并带白圈（"就是这一天"）

4 倍超采样再缩小，得到抗锯齿边缘。

用法：python tools/make_icons.py
"""
import os
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')

# 配色，与 colors.xml / ic_launcher_foreground.xml 一致
CORAL = (224, 120, 95)          # #E0785F
CORAL_DEEP = (200, 100, 78)
CREAM = (255, 248, 244)         # #FFF8F4
CORAL_LIGHT = (246, 187, 169)   # #F6BBA9

SUPERSAMPLE = 4

DENSITIES = {
    'mipmap-mdpi': 48,
    'mipmap-hdpi': 72,
    'mipmap-xhdpi': 96,
    'mipmap-xxhdpi': 144,
    'mipmap-xxxhdpi': 192,
}

# 108 视口里的几何常量
CARD_X0, CARD_Y0, CARD_X1, CARD_Y1, CARD_R = 26, 25, 82, 84, 10
STRIP_Y1 = 45          # 装订条下沿
BINDER_Y = 33
BINDER_R = 3
DOT_R = 4
MARK_CX, MARK_CY = 71, 67
MARK_R_HALO, MARK_R_GAP, MARK_R_CORE = 8.5, 6.5, 4.5
LIGHT_DOTS = [(39, 53), (55, 53), (71, 53), (39, 67), (55, 67)]


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def paint_foreground(d, S, k, ox, oy, color_fill=True):
    """在已缩放的画布上画卡片（108 视口坐标 → 画布坐标）"""
    def X(x): return (x - 54) * k + S / 2
    def Y(y): return (y - 54) * k + S / 2

    def rrect(x0, y0, x1, y1, r, fill):
        d.rounded_rectangle([X(x0), Y(y0), X(x1), Y(y1)],
                            radius=max(1, int(r * k)), fill=fill)

    def circle(cx, cy, r, fill):
        d.ellipse([X(cx - r), Y(cy - r), X(cx + r), Y(cy + r)], fill=fill)

    cream = CREAM + (255,)
    coral = CORAL + (255,)
    light = CORAL_LIGHT + (255,)

    # 卡片主体
    rrect(CARD_X0, CARD_Y0, CARD_X1, CARD_Y1, CARD_R, cream)
    # 装订条（先画圆角块，再把下沿补成直角）
    rrect(CARD_X0, CARD_Y0, CARD_X1, STRIP_Y1, CARD_R, coral)
    d.rectangle([X(CARD_X0), Y(CARD_R + CARD_Y0 + 1), X(CARD_X1), Y(STRIP_Y1)], fill=coral)
    # 装订环
    circle(41, BINDER_Y, BINDER_R, cream)
    circle(67, BINDER_Y, BINDER_R, cream)
    # 日期点
    for (cx, cy) in LIGHT_DOTS:
        circle(cx, cy, DOT_R, light)
    # 被标记的一天：浅珊瑚光环 + 米白间隙 + 实心珊瑚
    circle(MARK_CX, MARK_CY, MARK_R_HALO, light)
    circle(MARK_CX, MARK_CY, MARK_R_GAP, cream)
    circle(MARK_CX, MARK_CY, MARK_R_CORE, coral)


def draw_icon(size, shape='squircle', card_scale=1.30, with_background=True):
    S = size * SUPERSAMPLE
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    if with_background:
        # 竖向渐变背景
        bg = Image.new('RGBA', (S, S), (0, 0, 0, 0))
        bgd = ImageDraw.Draw(bg)
        for y in range(S):
            bgd.line([(0, y), (S, y)],
                     fill=lerp(CORAL, CORAL_DEEP, y / max(1, S - 1)) + (255,))
        mask = Image.new('L', (S, S), 0)
        md = ImageDraw.Draw(mask)
        if shape == 'circle':
            md.ellipse([0, 0, S - 1, S - 1], fill=255)
        else:
            md.rounded_rectangle([0, 0, S - 1, S - 1],
                                 radius=int(S * 0.22), fill=255)
        img.paste(bg, (0, 0), mask)

    k = (S / 108.0) * card_scale
    paint_foreground(d, S, k, 0, 0)
    return img.resize((size, size), Image.LANCZOS)


def main():
    made = []

    for folder, size in DENSITIES.items():
        out_dir = os.path.join(RES, folder)
        os.makedirs(out_dir, exist_ok=True)

        square = draw_icon(size, shape='squircle', card_scale=1.30)
        p1 = os.path.join(out_dir, 'ic_launcher.png')
        square.save(p1, 'PNG', optimize=True)
        made.append((os.path.relpath(p1, ROOT), size))

        round_icon = draw_icon(size, shape='circle', card_scale=1.24)
        p2 = os.path.join(out_dir, 'ic_launcher_round.png')
        round_icon.save(p2, 'PNG', optimize=True)
        made.append((os.path.relpath(p2, ROOT), size))

    # 高清预览目录（不属于 res，只作交付参考）
    preview_dir = os.path.join(ROOT, 'docs', 'icon-preview')
    os.makedirs(preview_dir, exist_ok=True)

    big = draw_icon(512, shape='squircle', card_scale=1.30)
    pb = os.path.join(preview_dir, 'icon-512.png')
    big.save(pb, 'PNG', optimize=True)
    made.append((os.path.relpath(pb, ROOT), 512))

    big_round = draw_icon(512, shape='circle', card_scale=1.24)
    pbr = os.path.join(preview_dir, 'icon-512-round.png')
    big_round.save(pbr, 'PNG', optimize=True)
    made.append((os.path.relpath(pbr, ROOT), 512))

    # 自适应图标前景层：透明底，缩放与 ic_launcher_foreground.xml 里的 1.12 一致
    fg = draw_icon(432, shape='squircle', card_scale=1.12, with_background=False)
    pf = os.path.join(preview_dir, 'foreground-432.png')
    fg.save(pf, 'PNG', optimize=True)
    made.append((os.path.relpath(pf, ROOT), 432))

    print('生成完成：')
    for path, size in made:
        full = os.path.join(ROOT, path)
        print(f'  {size:3d}px  {os.path.getsize(full) / 1024:6.1f} KB  {path}')
    print(f'\n共 {len(made)} 个文件')


if __name__ == '__main__':
    main()
