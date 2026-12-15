"""检查 Markdown 代码围栏是否成对闭合。"""
import sys
import os

FENCE = '`' * 3


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    bad = 0
    for dp, _, fs in os.walk(root):
        if '.git' in dp or 'build' in dp:
            continue
        for f in fs:
            if not f.endswith('.md'):
                continue
            p = os.path.join(dp, f)
            lines = open(p, encoding='utf-8').read().split('\n')
            open_at = None
            count = 0
            for i, ln in enumerate(lines, 1):
                if ln.strip().startswith(FENCE):
                    count += 1
                    if open_at is None:
                        open_at = i
                    else:
                        open_at = None
            rel = os.path.relpath(p, root)
            if open_at is not None:
                bad += 1
                print(f'  ✗ {rel}: 第 {open_at} 行的代码块未闭合（共 {count} 个围栏）')
            else:
                print(f'  ✓ {rel}: {count // 2} 个代码块')
    print(f'\n问题 {bad} 个')
    return 1 if bad else 0


if __name__ == '__main__':
    sys.exit(main())
