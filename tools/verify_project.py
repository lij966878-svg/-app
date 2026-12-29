"""
Android 工程静态一致性校验（无需 Android SDK）。

检查项：
  1. .kt 里引用的 R.id / R.string / R.layout / R.drawable / R.array / R.menu
     是否都能在 res/ 里找到定义（排除 android.R.* 与 Material/AppCompat 库自带资源）
  2. layout xml 里引用的 @string / @drawable / @style / @layout 是否存在
  3. strings.xml 里含占位符的条目，在 Kotlin 里必须被 String.format 包裹

用法：python tools/verify_project.py
"""
import os
import re
import sys
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')
SRC = os.path.join(ROOT, 'app', 'src', 'main', 'java')

# Material / AppCompat / AndroidX 库提供的资源前缀，本地无需定义
LIB_STYLE_PREFIXES = (
    'Widget.Material3', 'TextAppearance.Material3', 'Theme.Material3',
    'Widget.Material', 'TextAppearance.Material', 'Theme.Material',
    'Widget.AppCompat', 'TextAppearance.AppCompat', 'Theme.AppCompat',
    'Widget.MaterialComponents', 'ThemeOverlay.Material',
)
LIB_STRING_PREFIXES = (
    'appbar_', 'mtrl_', 'abc_', 'material_', 'character_counter',
    'password_toggle', 'error_icon', 'exposed_dropdown', 'summary_collapsed',
)


def is_lib_style(name):
    return any(name.startswith(p) for p in LIB_STYLE_PREFIXES)


def is_lib_string(name):
    return any(name.startswith(p) for p in LIB_STRING_PREFIXES)


# ---------------- 收集资源定义 ----------------

def collect_ids():
    ids = set()
    for dirpath, _, files in os.walk(RES):
        for f in files:
            if not f.endswith('.xml'):
                continue
            text = open(os.path.join(dirpath, f), encoding='utf-8').read()
            ids.update(re.findall(r'@\+id/(\w+)', text))
    return ids


def collect_named(kind):
    names = set()
    for dirpath, _, files in os.walk(RES):
        if not dirpath.startswith(os.path.join(RES, 'values')):
            continue
        for f in files:
            if not f.endswith('.xml'):
                continue
            text = open(os.path.join(dirpath, f), encoding='utf-8').read()
            names.update(re.findall(r'<%s\s+name="([^"]+)"' % kind, text))
            names.update(re.findall(r'<item\s+type="%s"\s+name="([^"]+)"' % kind, text))
    return names


def collect_files(subdir, ext):
    out = set()
    base = os.path.join(RES, subdir)
    if not os.path.isdir(base):
        return out
    for f in os.listdir(base):
        if f.endswith(ext):
            out.add(f[:-len(ext)])
    return out


def collect_drawables():
    """所有 drawable* 目录（drawable、drawable-nodpi、drawable-v24 …）里的文件都算资源。"""
    out = set()
    if not os.path.isdir(RES):
        return out
    for d in os.listdir(RES):
        if d == 'drawable' or d.startswith('drawable-'):
            base = os.path.join(RES, d)
            if not os.path.isdir(base):
                continue
            for f in os.listdir(base):
                if f.endswith(('.xml', '.png', '.webp', '.jpg')):
                    out.add(os.path.splitext(f)[0])
    return out


def collect_color_state_lists():
    """res/color/*.xml 颜色状态列表（ColorStateList）也是合法的 @color 资源。"""
    out = set()
    base = os.path.join(RES, 'color')
    if not os.path.isdir(base):
        return out
    for d in os.listdir(RES):
        if d == 'color' or d.startswith('color-'):
            base = os.path.join(RES, d)
            if not os.path.isdir(base):
                continue
            for f in os.listdir(base):
                if f.endswith('.xml'):
                    out.add(f[:-4])
    return out


def collect_arrays():
    names = set()
    for dirpath, _, files in os.walk(RES):
        if not dirpath.startswith(os.path.join(RES, 'values')):
            continue
        for f in files:
            if not f.endswith('.xml'):
                continue
            text = open(os.path.join(dirpath, f), encoding='utf-8').read()
            names.update(re.findall(r'<string-array\s+name="([^"]+)"', text))
            names.update(re.findall(r'<array\s+name="([^"]+)"', text))
    return names


IDS = collect_ids()
STRINGS = collect_named('string')
STYLES = collect_named('style')
COLORS = collect_named('color') | collect_color_state_lists()
LAYOUTS = collect_files('layout', '.xml')
DRAWABLES = collect_drawables()
MENUS = collect_files('menu', '.xml')
ARRAYS = collect_arrays()
XML_DIR = {f[:-4] for f in os.listdir(os.path.join(RES, 'xml'))} if os.path.isdir(os.path.join(RES, 'xml')) else set()

# mipmap：同一个名字会出现在多个密度目录里，取并集
MIPMAPS = set()
for d in os.listdir(RES):
    if d.startswith('mipmap'):
        base = os.path.join(RES, d)
        if os.path.isdir(base):
            for f in os.listdir(base):
                if f.endswith(('.png', '.xml', '.webp')):
                    MIPMAPS.add(os.path.splitext(f)[0])

KIND_MAP = {
    'id': IDS, 'string': STRINGS, 'layout': LAYOUTS, 'drawable': DRAWABLES,
    'menu': MENUS, 'array': ARRAYS, 'style': STYLES, 'color': COLORS,
    'xml': XML_DIR, 'mipmap': MIPMAPS,
}

problems = []
checked = 0
refs_by_kind = defaultdict(int)

kt_files = []
for dirpath, _, files in os.walk(SRC):
    for f in files:
        if f.endswith('.kt'):
            kt_files.append(os.path.join(dirpath, f))

# ---------------- 1. Kotlin 里的 R 引用 ----------------

for path in kt_files:
    text = open(path, encoding='utf-8').read()
    rel = os.path.relpath(path, ROOT)
    for kind, defined in KIND_MAP.items():
        # 排除 android.R.xxx：用负向后顾
        for m in re.finditer(r'(?<!android\.)\bR\.%s\.(\w+)' % kind, text):
            name = m.group(1)
            refs_by_kind[kind] += 1
            checked += 1
            if kind == 'style' and is_lib_style(name):
                continue
            if kind == 'string' and is_lib_string(name):
                continue
            if name not in defined:
                problems.append(f'[R.{kind}] {rel}: R.{kind}.{name} 未定义')

# ---------------- 2. layout 内部引用 ----------------

LAYOUT_REF_KINDS = {
    '@string/': STRINGS, '@drawable/': DRAWABLES, '@style/': STYLES,
    '@layout/': LAYOUTS, '@menu/': MENUS, '@array/': ARRAYS,
    '@color/': COLORS, '@xml/': XML_DIR,
}

for f in os.listdir(os.path.join(RES, 'layout')):
    if not f.endswith('.xml'):
        continue
    path = os.path.join(RES, 'layout', f)
    text = open(path, encoding='utf-8').read()
    for prefix, defined in LAYOUT_REF_KINDS.items():
        for m in re.finditer(re.escape(prefix) + r'([\w.]+)', text):
            name = m.group(1)
            checked += 1
            if name.startswith('android:'):
                continue
            if prefix == '@style/' and is_lib_style(name):
                continue
            if prefix == '@string/' and is_lib_string(name):
                continue
            if name not in defined:
                problems.append(f'[layout] layout/{f}: {prefix}{name} 未定义')

# ---------------- 3. 占位符必须被 String.format 包裹 ----------------

placeholder = {}
for dirpath, _, files in os.walk(os.path.join(RES, 'values')):
    for f in files:
        if not f.endswith('.xml'):
            continue
        text = open(os.path.join(dirpath, f), encoding='utf-8').read()
        for m in re.finditer(r'<string\s+name="([^"]+)"[^>]*>(.*?)</string>', text, re.S):
            name, body = m.group(1), m.group(2)
            cnt = len(re.findall(r'%\d+\$[sd]', body))
            if cnt:
                placeholder[name] = cnt

for path in kt_files:
    lines = open(path, encoding='utf-8').read().splitlines()
    rel = os.path.relpath(path, ROOT)
    for idx, line in enumerate(lines):
        for name, cnt in placeholder.items():
            token = f'getString(R.string.{name})'
            if token not in line:
                continue
            checked += 1
            # 检查本行或前 4 行内是否有 String.format
            window = '\n'.join(lines[max(0, idx - 4):idx + 1])
            if 'String.format' not in window:
                problems.append(
                    f'[string] {rel}:{idx + 1} 使用 R.string.{name}（{cnt} 个占位符）但未见 String.format'
                )

# ---------------- 汇总 ----------------

print('=== 资源定义 ===')
print(f'  ids       : {len(IDS)}')
print(f'  strings   : {len(STRINGS)}')
print(f'  layouts   : {len(LAYOUTS)}')
print(f'  drawables : {len(DRAWABLES)}')
print(f'  mipmaps   : {len(MIPMAPS)}')
print(f'  menus     : {len(MENUS)}')
print(f'  arrays    : {len(ARRAYS)}')
print(f'  styles    : {len(STYLES)}')

print('\n=== Kotlin 引用 ===')
for kind, n in sorted(refs_by_kind.items()):
    print(f'  R.{kind:10s}: {n}')

print(f'\n共检查 {checked} 条，问题 {len(problems)} 个')
if problems:
    print('\n=== 问题清单 ===')
    for p in problems[:60]:
        print('  ✗ ' + p)
    if len(problems) > 60:
        print(f'  … 还有 {len(problems) - 60} 个')
    sys.exit(1)

print('全部通过')
sys.exit(0)
