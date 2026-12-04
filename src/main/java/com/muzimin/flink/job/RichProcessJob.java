package com.muzimin.flink.job;

import org.apache.flink.table.api.TableEnvironment;

import java.util.Map;

/**
 * 自定义处理逻辑入口。step 里配 classpath 时，会反射创建该类的无参实例并调用 run。
 * 适用 SQL 表达不了的场景，比如自定义 source/sink、调用外部服务。
 */
public interface RichProcessJob {

    void run(TableEnvironment tEnv, Map<String, String> params);
}
