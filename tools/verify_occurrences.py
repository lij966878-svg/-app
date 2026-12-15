"""
验证 Occurrences.inRange —— 日历上重复事件的发生日枚举。

用法：python verify_occurrences.py
"""
from datetime import date, timedelta
import calendar

NONE, WEEKLY, MONTHLY, YEARLY, EVERY_N = 0, 1, 2, 3, 4


def add_months(d, months, original_day):
    y, m = d.year, d.month + months
    while m > 12:
        m -= 12
        y += 1
    while m < 1:
        m += 12
        y -= 1
    max_day = calendar.monthrange(y, m)[1]
    day = min(original_day, max_day) if original_day > 28 else original_day
    return date(y, m, day)


def add_years(d, years, original_day):
    y = d.year + years
    max_day = calendar.monthrange(y, d.month)[1]
    day = min(original_day, max_day) if original_day > 28 else original_day
    return date(y, d.month, day)


def next_occurrence(today, due, rtype, interval, extra=0):
    if rtype == NONE or interval < 0:
        return due
    step = 1 if interval == 0 else interval
    cur = due
    original_day = due.day
    field = {WEEKLY: 'week', MONTHLY: 'month', YEARLY: 'year', EVERY_N: 'day'}[rtype]

    guard = 0
    while (cur - today).days < 0 and guard < 10000:
        guard += 1
        if field == 'day' and step == 1:
            cur = today
            break
        if field == 'week':
            cur += timedelta(days=step * 7)
        elif field == 'month':
            cur = add_months(cur, step, original_day)
        elif field == 'year':
            cur = add_years(cur, step, original_day)
        else:
            cur += timedelta(days=step)

    if extra > 0:
        if field == 'week':
            cur += timedelta(days=step * 7 * extra)
        elif field == 'month':
            cur = add_months(cur, step * extra, original_day)
        elif field == 'year':
            cur = add_years(cur, step * extra, original_day)
        else:
            cur += timedelta(days=step * extra)
    return cur


def in_range(due, rtype, interval, from_date, to_date, max_iter=400):
    """对应 Occurrences.inRange"""
    if to_date < from_date:
        return []

    if rtype == NONE:
        return [due] if from_date <= due <= to_date else []

    result = []
    cursor = next_occurrence(from_date, due, rtype, interval)
    guard = 0
    while cursor <= to_date and guard < max_iter:
        guard += 1
        if cursor >= from_date:
            result.append(cursor)
        nxt = next_occurrence(cursor + timedelta(days=1), cursor, rtype, interval)
        if nxt <= cursor:
            break
        cursor = nxt
    return result


def check(name, cond, extra=''):
    print(('  PASS  ' if cond else '  FAIL  ') + name + (f'  [{extra}]' if extra else ''))
    return cond


def main():
    ok = True

    # 2026-12 区间
    m_start = date(2026, 12, 1)
    m_end = date(2026, 12, 31)

    print('=== 1. 不重复 ===')
    r = in_range(date(2026, 12, 14), NONE, 1, m_start, m_end)
    ok &= check('落在区间内返回 1 个', r == [date(2026, 12, 14)], r)
    r = in_range(date(2026, 6, 1), NONE, 1, m_start, m_end)
    ok &= check('不在区间内返回空', r == [], r)

    print('\n=== 2. 每周（2026-12 有 5 个周三）===')
    # 2026-12-02 是周三
    r = in_range(date(2026, 12, 2), WEEKLY, 1, m_start, m_end)
    ok &= check('每周事件本月应有 5 个发生日', len(r) == 5, f'{len(r)} 个: {[d.day for d in r]}')
    ok &= check('全部是周三', all(d.weekday() == 2 for d in r))
    ok &= check('是 2/9/16/23/30', [d.day for d in r] == [2, 9, 16, 23, 30], [d.day for d in r])

    print('\n=== 3. 每月 ===')
    r = in_range(date(2026, 1, 15), MONTHLY, 1, m_start, m_end)
    ok &= check('每月事件在 12 月只有 1 个', len(r) == 1, r)
    ok &= check('是 12 月 15 日', r == [date(2026, 12, 15)], r)

    print('\n=== 4. 每年 ===')
    r = in_range(date(2020, 12, 25), YEARLY, 1, m_start, m_end)
    ok &= check('每年事件在 12 月命中', r == [date(2026, 12, 25)], r)

    print('\n=== 5. 每 N 天 ===')
    r = in_range(date(2026, 11, 1), EVERY_N, 7, m_start, m_end)
    ok &= check('每 7 天事件本月有 4~5 个', 4 <= len(r) <= 5, f'{len(r)} 个: {[d.day for d in r]}')
    # 11/1 + 7k：11/29, 12/6, 12/13, 12/20, 12/27
    ok &= check('具体日期正确', [d.day for d in r] == [6, 13, 20, 27], [d.day for d in r])

    print('\n=== 6. 跨年重复的边界 ===')
    # 每年 1/1 的事件，在 2026-12 不应命中（下一次是 2027-01-01）
    r = in_range(date(2020, 1, 1), YEARLY, 1, m_start, m_end)
    ok &= check('每年 1/1 的事件 12 月不应命中', r == [], f'{len(r)} 个')

    # 每年 12/1 的事件，在 2026-12 应命中 12/1
    r = in_range(date(2018, 12, 1), YEARLY, 1, m_start, m_end)
    ok &= check('每年 12/1 的事件 12 月命中 12/1', r == [date(2026, 12, 1)], r)

    # 每年 12/31 的事件，应命中 12/31
    r = in_range(date(2018, 12, 31), YEARLY, 1, m_start, m_end)
    ok &= check('每年 12/31 的事件命中 12/31', r == [date(2026, 12, 31)], r)

    print('\n=== 7. 死循环防护 ===')
    r = in_range(date(1900, 1, 1), EVERY_N, 1, m_start, m_end)
    ok &= check('1900 年每 1 天事件返回整月', len(r) == 31, f'{len(r)} 个')

    print('\n=== 8. 边界 ===')
    ok &= check('区间反了返回空', in_range(date(2026, 12, 1), WEEKLY, 1, m_end, m_start) == [])
    r = in_range(date(2026, 12, 1), WEEKLY, 1, m_start, m_start)
    ok &= check('单日区间', len(r) == 1 and r[0] == date(2026, 12, 1), r)

    print('\n' + ('全部通过' if ok else '存在失败项'))
    return 0 if ok else 1


if __name__ == '__main__':
    raise SystemExit(main())
