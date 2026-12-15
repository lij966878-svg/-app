"""
验证 RepeatResolver 的重复推进行为（修正期望值版）。

把 Kotlin 实现等价映射成 Python，用固定「今天」做断言。
重点是原版的三个坑：
  1. 每 1 天 → 返回今天，不死循环
  2. 大小月钳制：1/31 + 1 月 = 2/28/29（不是 3/3）
  3. 每周 = +7*step 天

注意：断言的是「不早于今天的下一个发生日」，所以要先手算一遍。

用法：python verify_repeat.py
"""
from datetime import date, timedelta
import calendar

NONE, WEEKLY, MONTHLY, YEARLY, EVERY_N = 0, 1, 2, 3, 4


def add_months(d: date, months: int, original_day: int) -> date:
    """模拟 Calendar.add(MONTH, n) + 大小月钳制（原版核心细节 ②）"""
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


def add_years(d: date, years: int, original_day: int) -> date:
    y = d.year + years
    max_day = calendar.monthrange(y, d.month)[1]
    day = min(original_day, max_day) if original_day > 28 else original_day
    return date(y, d.month, day)


def resolve(today: date, due: date, rtype: int, interval: int, extra: int = 0) -> date:
    """对应 RepeatResolver.resolve 的公历分支"""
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


def check(name, got, expect):
    ok = got == expect
    print(('  PASS  ' if ok else '  FAIL  ') + name + ('' if ok else f'  期望 {expect} 实际 {got}'))
    return ok


def main():
    ok = True
    today = date(2026, 12, 14)   # 周一

    print('=== 1. 不重复 ===')
    ok &= check('NONE 原样返回', resolve(today, date(2020, 1, 1), NONE, 1), date(2020, 1, 1))

    print('\n=== 2. 每周（+7*step 天）===')
    # 2026-11-14 是周六；+7 天序列 11/14, 11/21, 11/28, 12/5, 12/12, 12/19
    ok &= check('每周：最近一次是 12/12，下一个 12/19',
                resolve(today, date(2026, 11, 14), WEEKLY, 1), date(2026, 12, 19))
    # 每两周：11/14, 11/28, 12/12, 12/26
    ok &= check('每两周：下一个 12/26',
                resolve(today, date(2026, 11, 14), WEEKLY, 2), date(2026, 12, 26))

    print('\n=== 3. 每月 + 大小月钳制 ===')
    ok &= check('1/31 事件，今天 2/1 → 2/28（平年钳制）',
                resolve(date(2026, 2, 1), date(2026, 1, 31), MONTHLY, 1), date(2026, 2, 28))
    ok &= check('1/31 事件，今天 2/1 → 2/29（闰年钳制）',
                resolve(date(2024, 2, 1), date(2024, 1, 31), MONTHLY, 1), date(2024, 2, 29))
    ok &= check('3/31 事件，今天 4/1 → 4/30',
                resolve(date(2026, 4, 1), date(2026, 3, 31), MONTHLY, 1), date(2026, 4, 30))
    ok &= check('1/31 事件，今天 3/1 → 3/31（2/28 已过）',
                resolve(date(2026, 3, 1), date(2026, 1, 31), MONTHLY, 1), date(2026, 3, 31))
    ok &= check('每两月：7/15 → 9/15 → 11/15 → 今天 12/14 → 次年 1/15',
                resolve(date(2026, 12, 14), date(2026, 7, 15), MONTHLY, 2), date(2027, 1, 15))
    ok &= check('15 号不触发钳制',
                resolve(date(2026, 12, 14), date(2026, 11, 15), MONTHLY, 1), date(2026, 12, 15))

    print('\n=== 4. 每年 ===')
    ok &= check('2/29 事件，今天 2026-06-01 → 2027-02-28（2026-02-28 已过）',
                resolve(date(2026, 6, 1), date(2024, 2, 29), YEARLY, 1), date(2027, 2, 28))
    ok &= check('2/29 事件，今天 2026-01-01 → 2026-02-28',
                resolve(date(2026, 1, 1), date(2024, 2, 29), YEARLY, 1), date(2026, 2, 28))
    ok &= check('普通每年：5/20 事件，今天 12/14 → 次年 5/20',
                resolve(today, date(2020, 5, 20), YEARLY, 1), date(2027, 5, 20))

    print('\n=== 5. 每 N 天 ===')
    ok &= check('每 1 天 → 就是今天（不死循环）',
                resolve(today, date(2026, 1, 1), EVERY_N, 1), today)
    ok &= check('每 1 天，即使原始日是 1900 年也不死循环',
                resolve(today, date(1900, 1, 1), EVERY_N, 1), today)
    # 2026-01-01 起每 7 天：1/1, 1/8, ... 347 天后 = 12/14? 347 不是 7 的倍数
    base = date(2026, 1, 1)
    n = (today - base).days // 7 + 1
    ok &= check(f'每 7 天 → 第 {n} 个周期',
                resolve(today, base, EVERY_N, 7), base + timedelta(days=7 * n))
    n100 = (today - base).days // 100 + 1
    ok &= check(f'每 100 天 → 第 {n100} 个周期',
                resolve(today, base, EVERY_N, 100), base + timedelta(days=100 * n100))

    print('\n=== 6. 里程碑（extraPeriods）===')
    # 注意语义：extra 是「先对齐到今天之后，再往后推 extra 期」
    # 也就是求「下一个里程碑」，不是「第 (1+extra) 个里程碑」
    # 今天 12/14：1/1+400 天 = 2027-02-05 已过今天的最近一期；再推 1 期 = +100 天
    ok &= check('每 100 天，extra=1 → 下一个里程碑（第 500 天）',
                resolve(today, date(2026, 1, 1), EVERY_N, 100, extra=1),
                date(2026, 1, 1) + timedelta(days=500))
    ok &= check('每 100 天，extra=0 → 最近一期（第 400 天）',
                resolve(today, date(2026, 1, 1), EVERY_N, 100),
                date(2026, 1, 1) + timedelta(days=400))
    ok &= check('每年，periodsAhead=2 → 第 3 年',
                resolve(date(2026, 1, 2), date(2026, 1, 1), YEARLY, 1, extra=2), date(2029, 1, 1))

    print('\n=== 7. 已过结束（不应多推一轮）===')
    ok &= check('到期日就是今天 → 原样返回',
                resolve(today, today, MONTHLY, 1), today)
    ok &= check('到期日在未来 → 原样返回',
                resolve(today, date(2027, 1, 1), MONTHLY, 1), date(2027, 1, 1))

    print('\n' + ('全部通过' if ok else '存在失败项'))
    return 0 if ok else 1


if __name__ == '__main__':
    raise SystemExit(main())
