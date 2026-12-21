package com.opendays.core

import java.util.Calendar

/**
 * 二十四节气（1900–2099）。
 *
 * 节气由太阳黄经决定，每年日期会有 1 天左右浮动（例如冬至在 12/21 或 12/22），
 * 不能按固定公历日期保存。这里使用覆盖 1900–2099 的预计算日期表：
 * 每年 24 个字符，字符为 base36 的“日”（1–31），顺序固定为
 * 小寒、大寒、立春、……、大雪、冬至，月份由下标推算（每两个节气一个月）。
 */
object SolarTerms {

    const val COUNT = 24

    private val NAMES = arrayOf(
        "小寒", "大寒", "立春", "雨水", "惊蛰", "春分",
        "清明", "谷雨", "立夏", "小满", "芒种", "夏至",
        "小暑", "大暑", "立秋", "处暑", "白露", "秋分",
        "寒露", "霜降", "立冬", "小雪", "大雪", "冬至"
    )

    private val DAYS = arrayOf(
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1900
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1901
        "6l5j6l6l6m7m8o8o8o9o8n8n", // 1902
        "6l5k7m6l7m7m8o9o9o9o8n8n", // 1903
        "7l5k6l5k6l6m7n8n8n9o8n7m", // 1904
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1905
        "6l5j6l6l6m6m8o8o8o9o8n8n", // 1906
        "6l5k7m6l7m7m8o9o9o9o8n8n", // 1907
        "7l5k6l5k6l6m7n8n8n9o8n7m", // 1908
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1909
        "6l5j6l6l6m6m8o8o8o9o8n8n", // 1910
        "6l5k7m6l7m7m8o9o9o9o8n8n", // 1911
        "7l5k6l5k6l6m7n8n8n9o8m7m", // 1912
        "6k4j6l5l6m6m8n8o8n9o8n8m", // 1913
        "6l4j6l5l6m6m8o8o8o9o8n8n", // 1914
        "6l5k6m6l6m7m8o8o9o9o8n8n", // 1915
        "6l5k6l5k6l6m7n8n8n8o8m7m", // 1916
        "6k4j6l5l6l6m8n8o8n9o8n8m", // 1917
        "6l4j6l5l6m6m8o8o8o9o8n8m", // 1918
        "6l5k6m6l6m7m8o8o9o9o8n8n", // 1919
        "6l5k6l5k6l6m7n8n8n8o8m7m", // 1920
        "6k4j6l5k6l6m8n8o8n9o8n7m", // 1921
        "6l4j6l5l6m6m8o8o8o9o8n8m", // 1922
        "6l5j6l6l6m7m8o8o9o9o8n8n", // 1923
        "6l5k6l5k6l6m7n8n8n8o8m7m", // 1924
        "6k4j6l5k6l6m8n8o8n9o8n7m", // 1925
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1926
        "6l5j6l6l6m7m8o8o9o9o8n8n", // 1927
        "6l5k6l5k6l6m7n8n8n8n7m7m", // 1928
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1929
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1930
        "6l5j6l6l6m7m8o8o8o9o8n8n", // 1931
        "6l5k6l5k6l6l7n8n8n8n7m7m", // 1932
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1933
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1934
        "6l5j6l6l6m6m8o8o8o9o8n8n", // 1935
        "6l5k6l5k6l6l7n8n8n8n7m7m", // 1936
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1937
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1938
        "6l5j6l6l6m6m8o8o8o9o8n8n", // 1939
        "6l5k6l5k6l6l7n8n8n8n7m7m", // 1940
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1941
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1942
        "6l5j6l6l6m6m8o8o8o9o8n8n", // 1943
        "6l5k6l5k5l6l7n8n8n8n7m7m", // 1944
        "6k4j6l5k6l6m7n8n8n8o8m7m", // 1945
        "6k4j6l5l6m6m8n8o8n9o8n8m", // 1946
        "6l4j6l5l6m6m8o8o8o9o8n8n", // 1947
        "6l5k5l5k5l6l7n7n8n8n7m7m", // 1948
        "5k4j6l5k6l6m7n8n8n8o8m7m", // 1949
        "6k4j6l5k6l6m8n8o8n9o8n8m", // 1950
        "6l4j6l5l6m6m8o8o8o9o8n8n", // 1951
        "6l5k5l5k5l6l7n7n8n8n7m7m", // 1952
        "5k4j6l5k6l6m7n8n8n8o8m7m", // 1953
        "6k4j6l5k6l6m8n8o8n9o8n7m", // 1954
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1955
        "6l5k5k5k5l6l7n7n8n8n7m7m", // 1956
        "5k4j6l5k6l6m7n8n8n8o8m7m", // 1957
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1958
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1959
        "6l5j5k5k5l6l7n7n7n8n7m7m", // 1960
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 1961
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1962
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1963
        "6l5j5k5k5l6l7n7n7n8n7m7m", // 1964
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 1965
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1966
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1967
        "6l5j5k5k5l5l7n7n7n8n7m7m", // 1968
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 1969
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1970
        "6l4j6l5l6m6m8n8o8o9o8n8m", // 1971
        "6l5j5k5k5l5l7n7n7n8n7m7m", // 1972
        "5k4j6l5k5l6l7n8n8n8n7m7m", // 1973
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1974
        "6l4j6l5l6m6m8n8o8n9o8n8m", // 1975
        "6l5j5k4k5l5l7n7n7n8n7m7m", // 1976
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 1977
        "6k4j6l5k6l6m7n8n8n8o8n7m", // 1978
        "6k4j6l5l6l6m8n8o8n9o8n8m", // 1979
        "6l5j5k4k5l5l7n7n7n8n7m7m", // 1980
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 1981
        "6k4j6l5k6l6m7n8n8n8o8m7m", // 1982
        "6k4j6l5k6l6m8n8o8n9o8n8m", // 1983
        "6l4j5k4k5l5l7m7n7n8n7m7m", // 1984
        "5k4j5l5k5l6l7n7n8n8n7m7m", // 1985
        "5k4j6l5k6l6m7n8n8n8o8m7m", // 1986
        "6k4j6l5k6l6m7n8o8n9o8n7m", // 1987
        "6l4j5k4k5l5l7m7n7n8n7m7l", // 1988
        "5k4j5k5k5l6l7n7n7n8n7m7m", // 1989
        "5k4j6l5k6l6l7n8n8n8o8m7m", // 1990
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1991
        "6l4j5k4k5l5l7m7n7n8n7m7l", // 1992
        "5k4i5k5k5l6l7n7n7n8n7m7m", // 1993
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 1994
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1995
        "6l4j5k4k5l5l7m7n7n8n7m7l", // 1996
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 1997
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 1998
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 1999
        "6l4j5k4k5l5l7m7n7n8n7m7l", // 2000
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2001
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 2002
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 2003
        "6l4j5k4k5l5l7m7n7n8n7m7l", // 2004
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2005
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2006
        "6k4j6l5k6l6m7n8n8n9o8n7m", // 2007
        "6l4j5k4k5l5l7m7n7m8n7m7l", // 2008
        "5k4i5k4k5l5l7n7n7n8n7m7m", // 2009
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2010
        "6k4j6l5k6l6m7n8n8n8o8n7m", // 2011
        "6l4j5k4k5k5l7m7n7m8n7m7l", // 2012
        "5k4i5k4k5l5l7m7n7n8n7m7m", // 2013
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2014
        "6k4j6l5k6l6m7n8n8n8o8m7m", // 2015
        "6k4j5k4j5k5l7m7n7m8n7m7l", // 2016
        "5k3i5k4k5l5l7m7n7n8n7m7m", // 2017
        "5k4j5l5k5l6l7n7n8n8n7m7m", // 2018
        "5k4j6l5k6l6l7n8n8n8o8m7m", // 2019
        "6k4j5k4j5k5l6m7m7m8n7m7l", // 2020
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2021
        "5k4j5k5k5l6l7n7n7n8n7m7m", // 2022
        "5k4j6l5k6l6l7n8n8n8o8m7m", // 2023
        "6k4j5k4j5k5l6m7m7m8n7m6l", // 2024
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2025
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2026
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 2027
        "6k4j5k4j5k5l6m7m7m8n7m6l", // 2028
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2029
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2030
        "5k4j6l5k6l6l7n8n8n8n7m7m", // 2031
        "6k4j5k4j5k5l6m7m7m8n7m6l", // 2032
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2033
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2034
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2035
        "6k4j5k4j5k5l6m7m7m8n7m6l", // 2036
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2037
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2038
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2039
        "6k4j5k4j5k5l6m7m7m8n7m6l", // 2040
        "5k3i5k4k5k5l7m7n7m8n7m7l", // 2041
        "5k4i5k4k5l5l7n7n7n8n7m7m", // 2042
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2043
        "6k4j5k4j5k5l6m7m7m7n7m6l", // 2044
        "5k3i5k4j5k5l7m7n7m8n7m7l", // 2045
        "5k4i5k4k5l5l7m7n7n8n7m7m", // 2046
        "5k4j6l5k5l6l7n7n8n8n7m7m", // 2047
        "6k4j5k4j5k5k6m7m7m7n7l6l", // 2048
        "5j3i5k4j5k5l6m7m7m8n7m7l", // 2049
        "5k3i5k4k5l5l7m7n7n8n7m7m", // 2050
        "5k4j5k5k5l6l7n7n7n8n7m7m", // 2051
        "5k4j5k4j5k5k6m7m7m7n7l6l", // 2052
        "5j3i5k4j5k5l6m7m7m8n7m7l", // 2053
        "5k3i5k4k5l5l7m7n7n8n7m7m", // 2054
        "5k4j5k5k5l5l7n7n7n8n7m7m", // 2055
        "5k4j5k4j5k5k6m7m7m7n7l6l", // 2056
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2057
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2058
        "5k4j5k5k5l5l7n7n7n8n7m7m", // 2059
        "5k4j5k4j5k5k6m7m7m7m6l6l", // 2060
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2061
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2062
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2063
        "5k4j5k4j5k5k6m7m7m7m6l6l", // 2064
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2065
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2066
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2067
        "5k4j5k4j4k5k6m6m7m7m6l6l", // 2068
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2069
        "5k3i5k4k5k5l7m7n7m8n7m7l", // 2070
        "5k4i5k5k5l5l7n7n7n8n7m7m", // 2071
        "5k4j5k4j4k5k6m6m7m7m6l6l", // 2072
        "5j3i5k4j5k5l6m7m7m7n7m6l", // 2073
        "5k3i5k4k5k5l7m7n7m8n7m7l", // 2074
        "5k4i5k4k5l5l7m7n7n8n7m7m", // 2075
        "5k4j5k4j4k5k6m6m7m7m6l6l", // 2076
        "5j3i5k4j5k5l6m7m7m7n7m6l", // 2077
        "5k3i5k4j5k5l6m7n7m8n7m7l", // 2078
        "5k4i5k4k5l5l7m7n7n8n7m7m", // 2079
        "5k4j5k4j4k5k6m6m7m7m6l6l", // 2080
        "5j3i5k4j5k5k6m7m7m7n7l6l", // 2081
        "5k3i5k4j5k5l6m7m7m8n7m7l", // 2082
        "5k3i5k4k5l5l7m7n7n8n7m7m", // 2083
        "5k4j4j4j4k5k6m6m6m7m6l6l", // 2084
        "4j3i5k4j5k5k6m7m7m7n7l6l", // 2085
        "5j3i5k4j5k5l6m7m7m8n7m7l", // 2086
        "5k3i5k4k5l5l7m7n7n8n7m7m", // 2087
        "5k4j4j4j4k4k6m6m6m7m6l6l", // 2088
        "4j3i5k4j5k5k6m7m7m7n7l6l", // 2089
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2090
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2091
        "5k4j4j4j4k4k6m6m6m7m6l6l", // 2092
        "4j3i5k4j5k5k6m7m7m7m6l6l", // 2093
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2094
        "5k3i5k4k5l5l7m7n7n8n7m7l", // 2095
        "5k4i4j4j4k4k6m6m6m7m6l6l", // 2096
        "4j3i5k4j5k5k6m6m7m7m6l6l", // 2097
        "5j3i5k4j5k5l6m7m7m8n7m6l", // 2098
        "5k3i5k4k5l5l7m7n7n8n7m7l" // 2099
    )

    private const val MIN_YEAR = 1900
    private const val MAX_YEAR = 2099

    /** 节气名（0 = 小寒 … 23 = 冬至）；越界返回 null */
    fun nameAt(index: Int): String? = NAMES.getOrNull(index)

    /** 节气名对应的下标；不是节气名返回 -1 */
    fun indexOfName(name: String): Int = NAMES.indexOf(name.trim())

    /** 某年某节气的日期（当天 0 点）；年份或下标越界返回 null */
    fun dateOf(year: Int, index: Int): Calendar? {
        if (year !in MIN_YEAR..MAX_YEAR || index !in 0 until COUNT) return null
        val day = Character.digit(DAYS[year - MIN_YEAR][index], 36)
        if (day <= 0) return null
        val month = index / 2 + 1
        return Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
    }

    /** 某天的节气下标（0..23）；不是节气返回 -1 */
    fun indexOn(cal: Calendar): Int {
        val year = cal.get(Calendar.YEAR)
        if (year !in MIN_YEAR..MAX_YEAR) return -1
        val month = cal.get(Calendar.MONTH) + 1
        val day = cal.get(Calendar.DAY_OF_MONTH)
        val start = (month - 1) * 2
        for (index in start until (start + 2).coerceAtMost(COUNT)) {
            val d = DAYS[year - MIN_YEAR][index]
            if (Character.digit(d, 36) == day) return index
        }
        return -1
    }

    /** 某天的节气名；不是节气返回 null */
    fun nameOf(cal: Calendar): String? {
        val index = indexOn(cal)
        return if (index >= 0) NAMES[index] else null
    }

    /** 不早于 [from]（按日期比较）的下一个该节气日期；找不到返回 null */
    fun nextDateOnOrAfter(index: Int, from: Calendar): Calendar? {
        if (index !in 0 until COUNT) return null
        val start = (from.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        var year = start.get(Calendar.YEAR).coerceAtLeast(MIN_YEAR)
        while (year <= MAX_YEAR) {
            val date = dateOf(year, index)
            if (date != null && DateHelper.daysBetween(start, date) >= 0) return date
            year++
        }
        return null
    }
}
