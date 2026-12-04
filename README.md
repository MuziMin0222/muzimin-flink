# muzimin-flink

用 yaml 定义 Flink SQL 任务，打成一个 jar 提交到 Flink 集群。思路和 [muzimin-spark](../muzimin-spark) 一样，只是把 Spark 换成了 Flink Table API。

```yaml
appName: kafka-to-doris
tables:
  kafka_source:
    schema: |
      order_id BIGINT,
      amount DECIMAL(10, 2)
    options:
      connector: kafka
      topic: ods_order
      properties.bootstrap.servers: 127.0.0.1:9092
      format: json
steps:
  - dataFrameName: order_summary
    sql: SELECT order_id, amount FROM kafka_source WHERE amount > 0
outputs:
  - dataFrameName: order_summary
    table: doris_sink
```

## 快速开始

```bash
# 1. 打包，需要 JDK 8 或 11（Flink 1.14 不支持 JDK 17+），产物是 JDK 8 字节码
mvn clean package -DskipTests

# 2. 提交
/Users/muzimin/opt/flink-1.14.3/bin/flink run \
  -c com.muzimin.flink.Application \
  target/muzimin-flink-1.0.jar \
  -c examples/datagen-to-print.yaml

# 3. 看看作业
/Users/muzimin/opt/flink-1.14.3/bin/flink list
```

`examples/datagen-to-print.yaml` 只用内置的 datagen / print connector，不依赖任何外部组件，适合先验证链路通不通。第 2 步需要本机有跑着的 Flink 集群。

### 本地直接跑（不启集群）

```bash
./bin/run-local.sh -c examples/datagen-to-print.yaml -d 20240101
```

脚本会把 pom 里的 Flink 依赖拼成 classpath 再执行，第一次会自己 `mvn package`。
> 如果本机 `flink run` 报 `Flink distribution jar not found in .../lib`，是 Flink 安装目录缺 `flink-dist_2.12-<版本>.jar`，跟本项目无关，补上这个 jar 就好。

### IDE 里直接 run main

IDEA 之类的 IDE 直接把 `Application` 当 main 跑也行，需要 classpath 上有 planner（`flink-table-planner_2.12`）。pom 里已经按 `provided` 引入，IDEA 勾上 "Include dependencies with Provided scope" 即可，否则会报：

```
TableException: Could not instantiate the executor. Make sure a planner module is on the classpath
```

命令行参数 `-c` 和 `--conf` 等价，IDE 的 Program arguments 里写 `--conf examples/datagen-to-print.yaml` 就行。

> **别直接 `java -jar` / `java -cp target/muzimin-flink-1.0.jar`**：jar 里只有业务代码和 jackson，flink、slf4j 全是 `provided`（跟着集群走）。裸跑会报
> `NoClassDefFoundError: org/slf4j/LoggerFactory`，而且补上 slf4j 之后还会缺 flink runtime、planner，跑不起来。要么用上面的脚本，要么交给 `flink run`。

## 目录结构

```
src/main/java/com/muzimin/flink/
├── Application.java                     入口
├── configuration/
│   ├── Configuration.java               yaml 对应的配置类
│   └── ConfigurationParser.java         命令行解析 + yaml 解析 + 变量替换
├── job/
│   ├── Job.java                         yaml -> 建表 / 建视图 / INSERT
│   └── RichProcessJob.java              SQL 表达不了的逻辑走这里
└── utils/                               文件、日期、时长工具
examples/                                示例 yaml 和 sql
bin/run-local.sh                         本地不启集群直接跑
```

## 命令行参数

| 参数 | 说明 |
| --- | --- |
| `-c, --conf` | yaml 配置文件路径，必填 |
| `-d, --dt` | `dt` 变量，`yyyyMMdd`，默认当天 |
| `-p, --parseDt` | `parseDt` 变量，`yyyy-MM-dd`，默认由 dt 推导 |
| `-v, --variable` | 变量文件，`key=value` 一行一个 |
| `-m, --mode` | `streaming` / `batch`，覆盖 yaml 里的 `env.mode` |
| `-h, --help` | 用法 |

## 内置变量

yaml 里的 `${变量}` 和 `.sql` 文件里的 `${变量}` 都会被替换，未定义的变量替换成空串。

| 变量 | 值 |
| --- | --- |
| `dt` | `20240101` |
| `parseDt` | `2024-01-01` |
| `yesterdayDt` / `tomorrowDt` | 前一天 / 后一天，`yyyyMMdd` |
| `yesterdayParseDt` / `tomorrowParseDt` | 前一天 / 后一天，`yyyy-MM-dd` |
| `toYear` | `2024` |

优先级：yaml 里 `variables` 定义的 > 命令行 `-v` 变量文件 > 内置日期变量 > 环境变量。

## 配置说明

### env

| 字段 | 说明 |
| --- | --- |
| `mode` | `streaming`（默认）/ `batch` |
| `parallelism` | 并行度 |
| `checkpointInterval` | 例 `60s`、`5min`；不填表示不开 checkpoint |
| `checkpointMode` | `exactly_once`（默认）/ `at_least_once` |
| `checkpointStorage` | 例 `file:///tmp/ckp`、`hdfs:///flink/ckp` |
| `minPauseBetweenCheckpoints` | 两次 checkpoint 的最小间隔 |
| `restart` | `type`：`fixed-delay`（默认）/ `failure-rate` / `none`，配合 `attempts`、`delay`、`failures`、`failureRateInterval` |
| `config` | 任意 TableConfig，key/value 原样写进去，例如 `table.exec.mini-batch.enabled` |

### tables

key 是表名，两种写法：

```yaml
# 写法一：schema + options
tables:
  my_table:
    schema: |
      id INT,
      name STRING
    options:
      connector: kafka
      topic: t

# 写法二：直接给完整 ddl
tables:
  my_table:
    ddl: |
      CREATE TEMPORARY TABLE my_table (id INT) WITH ('connector' = 'datagen')
```

`schema` 里面可以写 `WATERMARK FOR ...`、`PRIMARY KEY (...)` 等任意 Flink 列定义。

### steps

按顺序执行，三种来源三选一：

```yaml
steps:
  # SELECT -> 建临时视图，视图名就是 dataFrameName
  - dataFrameName: order_summary
    sql: SELECT * FROM kafka_source WHERE amount > 0

  # 从文件读 SQL，路径相对提交作业时的当前目录
  - dataFrameName: order_summary
    file: examples/sql/order_summary.sql

  # INSERT 直接作为作业提交
  - sql: INSERT INTO doris_sink SELECT * FROM order_summary

  # 自定义代码
  - classpath: com.example.MyJob
    params:
      foo: bar
```

所有 INSERT 会收集到一个 `StatementSet` 里一次性提交，作业名取 `appName`。没有 INSERT 的 `SELECT` 只建视图，不会跑作业。

### outputs

等价于执行 `INSERT INTO <table> SELECT * FROM <dataFrameName>`：

```yaml
outputs:
  - dataFrameName: order_summary
    table: doris_sink
```

### udfs / catalog

```yaml
udfs:
  my_hash: com.example.MyHashFunction

catalog:
  name: my_hive
  defaultDatabase: ods
  options:
    type: hive
    hive-conf-dir: /etc/hive/conf
```

UDF 类需要实现 `ScalarFunction` / `TableFunction` / `AggregateFunction` 之一。

## connector

框架本身不带任何 connector，用的就是 Flink 自带的 SQL connector。缺什么就把对应 jar 丢到 `$FLINK_HOME/lib/` 下，或者在作业里用 `pipeline.jars` 带上，例如：

```bash
flink run -c com.muzimin.flink.Application \
  -j flink-sql-connector-kafka_2.12-1.14.3.jar \
  target/muzimin-flink-1.0.jar -c job.yaml
```

## 自定义处理逻辑

SQL 表达不了的场景（自定义 source/sink、调外部服务）实现 `RichProcessJob`：

```java
public class MyJob implements RichProcessJob {
    @Override
    public void run(TableEnvironment tEnv, Map<String, String> params) {
        tEnv.executeSql("CREATE TEMPORARY VIEW v AS SELECT 1 AS a");
    }
}
```

在 yaml 里用 `classpath` 引用即可，类需要有 public 无参构造函数。

## 改 Flink 版本

改 `pom.xml` 里两个属性即可：

```xml
<flink.version>1.14.3</flink.version>
<scala.binary.version>2.12</scala.binary.version>
```

Flink 依赖都是 `provided`，不会打进 jar，跟着集群走。

## 测试

```bash
mvn test
```

测试会在本地跑一遍 datagen -> 视图 -> print 的完整提交链路，SQL 拼错、配置解析错都会挂在这。
