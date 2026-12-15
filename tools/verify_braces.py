"""
Kotlin/Java 源码括号配平检查（状态机版）。

比之前用正则的版本准确：
  · 正确处理 "..." 字符串（含 ${...} 模板、转义）
  · 正确处理 \"\"\"...\"\"\" 原始字符串
  · 正确处理 '...' 字符字面量
  · 正确处理 // 行注释和 /* */ 块注释（可嵌套 KDoc）

用法：python tools/verify_braces.py [目录]
"""
import os
import sys

ROOT = sys.argv[1] if len(sys.argv) > 1 else os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'app', 'src'
)


def check(path):
    """返回 (行号, 错误描述) 列表"""
    src = open(path, encoding='utf-8').read()
    stack = []          # (char, line)
    errors = []
    i = 0
    line = 1
    n = len(src)

    while i < n:
        ch = src[i]

        # 换行
        if ch == '\n':
            line += 1
            i += 1
            continue

        # 行注释
        if ch == '/' and i + 1 < n and src[i + 1] == '/':
            while i < n and src[i] != '\n':
                i += 1
            continue

        # 块注释（含 KDoc，支持嵌套）
        if ch == '/' and i + 1 < n and src[i + 1] == '*':
            depth = 1
            i += 2
            while i < n and depth > 0:
                if src[i] == '\n':
                    line += 1
                elif src[i] == '/' and i + 1 < n and src[i + 1] == '*':
                    depth += 1
                    i += 1
                elif src[i] == '*' and i + 1 < n and src[i + 1] == '/':
                    depth -= 1
                    i += 1
                i += 1
            continue

        # 原始字符串 """ ... """
        if src.startswith('"""', i):
            i += 3
            while i < n and not src.startswith('"""', i):
                if src[i] == '\n':
                    line += 1
                i += 1
            i += 3
            continue

        # 普通字符串 "..."
        if ch == '"':
            i += 1
            while i < n:
                if src[i] == '\\':
                    i += 2
                    continue
                if src[i] == '"':
                    i += 1
                    break
                if src[i] == '\n':
                    line += 1
                i += 1
            continue

        # 字符字面量 '...'
        if ch == "'":
            i += 1
            while i < n:
                if src[i] == '\\':
                    i += 2
                    continue
                if src[i] == "'":
                    i += 1
                    break
                i += 1
            continue

        # 括号
        if ch in '({[':
            stack.append((ch, line))
        elif ch in ')}]':
            pairs = {')': '(', '}': '{', ']': '['}
            if not stack:
                errors.append((line, f'多余的右括号 {ch}'))
            else:
                top, top_line = stack.pop()
                if top != pairs[ch]:
                    errors.append(
                        (line, f'{ch} 与第 {top_line} 行的 {top} 不匹配')
                    )
        i += 1

    for ch, ln in stack:
        errors.append((ln, f'未闭合的 {ch}'))

    return errors


def main():
    targets = []
    for dp, _, fs in os.walk(ROOT):
        for f in fs:
            if f.endswith(('.kt', '.kts', '.java')):
                targets.append(os.path.join(dp, f))

    bad = 0
    for path in sorted(targets):
        errs = check(path)
        if errs:
            bad += 1
            rel = os.path.relpath(path, ROOT)
            print(f'  ✗ {rel}')
            for ln, msg in errs[:5]:
                print(f'      line {ln}: {msg}')

    print(f'\n检查 {len(targets)} 个源文件，{bad} 个有问题')
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main())
