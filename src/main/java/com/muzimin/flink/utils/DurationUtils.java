package com.muzimin.flink.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把 "60s"、"5min" 这类时长转成毫秒；纯数字按毫秒处理。
 */
public class DurationUtils {

    private static final Pattern DURATION = Pattern.compile("^\\s*(\\d+)\\s*([a-zA-Z]*)\\s*$");

    public static long toMillis(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0L;
        }
        Matcher matcher = DURATION.matcher(value);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("无法解析的时长：" + value + "，示例：500ms、60s、5min、1h");
        }
        long number = Long.parseLong(matcher.group(1));
        String unit = matcher.group(2).toLowerCase();
        switch (unit) {
            case "":
            case "ms":
                return number;
            case "s":
            case "sec":
            case "second":
            case "seconds":
                return number * 1000L;
            case "m":
            case "min":
            case "minute":
            case "minutes":
                return number * 60_000L;
            case "h":
            case "hour":
            case "hours":
                return number * 3_600_000L;
            case "d":
            case "day":
            case "days":
                return number * 86_400_000L;
            default:
                throw new IllegalArgumentException("不支持的时间单位：" + value);
        }
    }
}
