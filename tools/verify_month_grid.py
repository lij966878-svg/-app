"""
验证 MonthGrid 的网格计算（与 Kotlin 实现等价映射）。

重点：
  1. 固定 42 格
  2. 首格是周日（Calendar.SUNDAY = 1 → 偏移 = DAY_OF_WEEK - 1）
  3. 本月天数完整且连续
  4. 补位格来自上月/下月

用法：python verify_month_grid.py
"""
import calendar
from datetime import date, timedelta

ROWS, COLS = 6, 7
CELL_COUNT = ROWS * COLS


def build(year, month, today):
    """对应 MonthGrid.build"""
    month = max(1, min(12, month))
    year = max(1900, min(2099, year))

    first_of_month = date(year, month, 1)
    # Python 的 weekday(): 周一=0 … 周日=6
    # Java 的 DAY_OF_WEEK: 周日=1 … 周六=7
    # 两者关系：java_dow = (python_weekday + 1) % 7 + 1
    python_dow = first_of_month.weekday()          # 周一=0
    java_dow = (python_dow + 1) % 7 + 1             # 周日=1
    leading_blanks = java_dow - 1

    grid_start = first_of_month - timedelta(days=leading_blanks)

    cells = []
    for i in range(CELL_COUNT):
        d = grid_start + timedelta(days=i)
        in_month = (d.year == year and d.month == month)
        cells.append({
            'date': d,
            'year': d.year,
            'month': d.month,
            'day': d.day,
            'in_current_month': in_month,
            'is_today': d == today,
            'day_of_month_index': d.day if in_month else -1,
        })
    return {'year': year, 'month': month, 'cells': cells}


def check(name, cond, extra=''):
    print(('  PASS  ' if cond else '  FAIL  ') + name + (f'  [{extra}]' if extra else ''))
    return cond


def main():
    ok = True
    today = date(2026, 12, 14)

    print('=== 1. 网格结构 ===')
    m = build(2026, 12, today)
    ok &= check('固定 42 格', len(m['cells']) == CELL_COUNT, len(m['cells']))
    first = m['cells'][0]['date']
    ok &= check('首格是周日', first.weekday() == 6, first.strftime('%Y-%m-%d %A'))

    print('\n=== 2. 本月连续完整 ===')
    in_month = [c for c in m['cells'] if c['in_current_month']]
    ok &= check('2026-12 共 31 天', len(in_month) == 31, len(in_month))
    ok &= check('日期连续 1..31',
                [c['day'] for c in in_month] == list(range(1, 32)))

    print('\n=== 3. 今天标记 ===')
    todays = [c for c in m['cells'] if c['is_today']]
    ok &= check('恰好一个今天', len(todays) == 1, len(todays))
    ok &= check('今天是 12/14', todays and todays[0]['day'] == 14)

    print('\n=== 4. 各月天数与首格 ===')
    for year, month, expect_days in [
        (2026, 1, 31), (2026, 2, 28), (2024, 2, 29), (2026, 4, 30),
        (2026, 12, 31), (2025, 2, 28),
    ]:
        mm = build(year, month, today)
        days = len([c for c in mm['cells'] if c['in_current_month']])
        first_dow = mm['cells'][0]['date'].weekday()
        ok &= check(
            f'{year}-{month:02d} 天数 {expect_days}',
            days == expect_days and first_dow == 6,
            f'实际 {days} 天，首格周{["一","二","三","四","五","六","日"][first_dow]}'
        )

    print('\n=== 5. 补位格来源 ===')
    m2 = build(2026, 3, today)
    first_in = next(c for c in m2['cells'] if c['in_current_month'])
    prev_cells = [c for c in m2['cells'] if not c['in_current_month'] and c['date'] < date(2026, 3, 1)]
    next_cells = [c for c in m2['cells'] if not c['in_current_month'] and c['date'] > date(2026, 3, 31)]
    ok &= check('3 月前有补位（来自 2 月）',
                all(c['month'] == 2 for c in prev_cells),
                f'{len(prev_cells)} 格')
    ok &= check('3 月后有补位（来自 4 月）',
                all(c['month'] == 4 for c in next_cells),
                f'{len(next_cells)} 格')

    print('\n=== 6. 全年 12 个月都完整 ===')
    all_ok = True
    for month in range(1, 13):
        mm = build(2026, month, today)
        expected = calendar.monthrange(2026, month)[1]
        actual = len([c for c in mm['cells'] if c['in_current_month']])
        if actual != expected or mm['cells'][0]['date'].weekday() != 6:
            all_ok = False
            print(f'    ✗ 2026-{month:02d}: {actual}/{expected}')
    ok &= check('2026 全年 12 个月网格正确', all_ok)

    print('\n=== 7. 边界 ===')
    ok &= check('月 0 修正为 1', build(2026, 0, today)['month'] == 1)
    ok &= check('月 13 修正为 12', build(2026, 13, today)['month'] == 12)

    print('\n' + ('全部通过' if ok else '存在失败项'))
    return 0 if ok else 1


if __name__ == '__main__':
    raise SystemExit(main())
