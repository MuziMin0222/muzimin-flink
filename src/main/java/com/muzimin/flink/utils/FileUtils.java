package com.muzimin.flink.utils;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 配置文件读取 + ${变量} 替换。
 */
public class FileUtils {

    /**
     * ${变量名}，变量名里不允许再嵌套 ${}
     */
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}]+)}");

    /**
     * 读取文本文件，并把 ${变量} 替换成 variables 中的值，未定义的变量替换为空串。
     */
    public static String readFile(String path, Map<String, String> variables) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            String content = reader.lines().collect(Collectors.joining(System.lineSeparator()));
            return substitute(content, variables);
        } catch (IOException e) {
            throw new UncheckedIOException("读取文件失败：" + path, e);
        }
    }

    public static String substitute(String text, Map<String, String> variables) {
        if (text == null || text.isEmpty() || variables == null) {
            return text;
        }
        Matcher matcher = VARIABLE.matcher(text);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String value = variables.get(matcher.group(1));
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(value == null ? "" : value));
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /**
     * 读取 key=value 形式的变量文件
     */
    public static Map<String, String> readProperties(String path) {
        Map<String, String> properties = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(path), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) {
                    continue;
                }
                int index = line.indexOf('=');
                properties.put(line.substring(0, index).trim(), line.substring(index + 1).trim());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("读取变量文件失败：" + path, e);
        }
        return properties;
    }
}
