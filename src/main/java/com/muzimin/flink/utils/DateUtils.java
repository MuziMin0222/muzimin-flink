package com.muzimin.flink.utils;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 日期变量。和 muzimin-spark 的变量列表保持一致，方便两边任务互相迁移。
 */
public class DateUtils {

    public static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyyMMdd");
    public static final DateTimeFormatter PARSE_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    public static final DateTimeFormatter YEAR = DateTimeFormatter.ofPattern("yyyy");

    public static LocalDate parseDt(String dt) {
        return LocalDate.parse(dt, DT);
    }

    public static String format(LocalDate date, DateTimeFormatter formatter) {
        return date.format(formatter);
    }

    /**
     * dt（yyyyMMdd）转成 yyyy-MM-dd
     */
    public static String toParseDt(String dt) {
        return format(parseDt(dt), PARSE_DT);
    }

    public static boolean isValidDt(String dt) {
        try {
            parseDt(dt);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
