package com.muzimin.flink.configuration;

import java.util.List;
import java.util.Map;

/**
 * 任务配置，字段名与 yaml 中的 key 一一对应（忽略大小写）。
 * 字段全部 public，jackson 直接按字段名反序列化，省掉一堆 getter/setter。
 */
public class Configuration {

    /**
     * 任务名称，作用等价于 spark-submit --name
     */
    public String appName = "muzimin-flink";

    public Env env = new Env();

    /**
     * 可选，创建并切换 catalog，例如 hive
     */
    public Catalog catalog;

    /**
     * 表定义，key 是表名，等价于 muzimin-spark 的 inputs
     */
    public Map<String, Table> tables;

    /**
     * 自定义函数：函数名 -> ScalarFunction/TableFunction/AggregateFunction 类全名
     */
    public Map<String, String> udfs;

    /**
     * 执行步骤，按配置顺序执行
     */
    public List<Step> steps;

    /**
     * 数据写出，等价于 muzimin-spark 的 output
     */
    public List<Output> outputs;

    /**
     * 配置文件中可引用的变量（命令行变量 + yaml variables 合并后的结果），供 .sql 文件替换
     */
    public Map<String, String> variables;

    public static class Env {
        /**
         * streaming / batch，默认 streaming
         */
        public String mode = "streaming";
        public Integer parallelism;
        /**
         * 例：60s、5min，不填或 0 表示不开启 checkpoint
         */
        public String checkpointInterval;
        /**
         * exactly_once / at_least_once
         */
        public String checkpointMode = "exactly_once";
        public String checkpointStorage;
        public String minPauseBetweenCheckpoints;
        /**
         * 不填则使用集群的默认重启策略
         */
        public Restart restart;
        /**
         * 任意 flink 配置，逐条以 SET 'k' = 'v' 生效，例如 table.exec.mini-batch.enabled
         */
        public Map<String, Object> config;
    }

    public static class Restart {
        /**
         * fixed-delay / failure-rate / none
         */
        public String type = "fixed-delay";
        /**
         * fixed-delay：重启次数
         */
        public Integer attempts = 3;
        /**
         * fixed-delay：每次重启的间隔
         */
        public String delay = "10s";
        /**
         * failure-rate：单位时间内的失败次数上限
         */
        public Integer failures = 3;
        public String failureRateInterval = "5min";
    }

    public static class Catalog {
        public String name;
        public String defaultDatabase;
        public Map<String, Object> options;
    }

    public static class Table {
        /**
         * 完整建表语句，配置后忽略 schema/options
         */
        public String ddl;
        /**
         * 列定义，原样拼进 CREATE TABLE 的括号里，支持 watermark、PRIMARY KEY 等
         */
        public String schema;
        /**
         * 原样透传给 Flink connector 的属性
         */
        public Map<String, Object> options;
    }

    public static class Step {
        /**
         * 视图名。sql 是 SELECT 时，会创造成临时视图；sql 是 INSERT 时该字段可不填
         */
        public String dataFrameName;
        public String sql;
        /**
         * sql 文件路径，配置文件中支持 ${dt} 之类的变量
         */
        public String file;
        /**
         * 实现 RichProcessJob 接口的类全名，用于 SQL 表达不了的逻辑
         */
        public String classpath;
        public Map<String, String> params;
    }

    public static class Output {
        /**
         * step 中定义的视图名
         */
        public String dataFrameName;
        /**
         * 目标表名
         */
        public String table;
    }
}
