package com.muzimin.flink.configuration;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.muzimin.flink.utils.DateUtils;
import com.muzimin.flink.utils.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 解析命令行参数和 yaml 配置文件，产出 {@link Configuration}。
 */
public class ConfigurationParser {

    private static final Logger LOG = LoggerFactory.getLogger(ConfigurationParser.class);

    private static final ObjectMapper MAPPER = new ObjectMapper(new YAMLFactory())
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(MapperFeature.ACCEPT_CASE_INSENSITIVE_PROPERTIES, true);

    private static final String USAGE = String.join(System.lineSeparator(),
            "用法: flink run -c com.muzimin.flink.Application muzimin-flink.jar -c job.yaml",
            "  -c, --conf      yaml 配置文件路径（必填）",
            "  -d, --dt        dt 变量，yyyyMMdd，默认取当天",
            "  -p, --parseDt   parseDt 变量，yyyy-MM-dd，默认由 dt 推导",
            "  -v, --variable  变量文件路径，key=value 形式",
            "  -m, --mode      streaming / batch，覆盖 yaml 中的 env.mode");

    public static Configuration parse(String[] args) {
        Cli cli = Cli.parse(args);
        if (cli.help) {
            System.out.println(USAGE);
            System.exit(0);
        }
        if (cli.conf == null) {
            throw new IllegalArgumentException("缺少 -c/--conf 参数" + System.lineSeparator() + USAGE);
        }

        // 第一遍读原文件，先把 yaml 里 variables 定义的变量收集起来，
        // 否则写在 yaml 里的 ${var} 会被当成未定义变量替换成空串
        Configuration bootstrap = parseYaml(cli.conf, FileUtils.readFile(cli.conf, null));

        Map<String, String> variables = new HashMap<>(System.getenv());
        variables.putAll(dateVariables(cli));
        if (cli.variable != null) {
            variables.putAll(FileUtils.readProperties(cli.variable));
        }
        if (bootstrap != null && bootstrap.variables != null) {
            variables.putAll(bootstrap.variables);
        }

        // 第二遍带着全部变量替换后正式解析
        Configuration configuration = parseYaml(cli.conf, FileUtils.readFile(cli.conf, variables));
        if (configuration == null) {
            throw new IllegalArgumentException("配置文件内容为空：" + cli.conf);
        }
        if (configuration.env == null) {
            configuration.env = new Configuration.Env();
        }
        if (cli.mode != null) {
            configuration.env.mode = cli.mode;
        }
        configuration.variables = variables;

        LOG.info("配置解析完成，任务名：{}，模式：{}，表：{} 个，步骤：{} 个",
                configuration.appName,
                configuration.env.mode,
                configuration.tables == null ? 0 : configuration.tables.size(),
                configuration.steps == null ? 0 : configuration.steps.size());
        return configuration;
    }

    private static Configuration parseYaml(String path, String content) {
        try {
            return MAPPER.readValue(content, Configuration.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("解析配置文件失败：" + path, e);
        }
    }

    /**
     * 内置时间变量，与 muzimin-spark 保持一致
     */
    static Map<String, String> dateVariables(Cli cli) {
        String dt = cli.dt != null ? cli.dt : LocalDate.now().format(DateUtils.DT);
        if (!DateUtils.isValidDt(dt)) {
            throw new IllegalArgumentException("-d/--dt 需要是 yyyyMMdd 格式，当前值：" + dt);
        }
        LocalDate date = DateUtils.parseDt(dt);
        String parseDt = cli.parseDt != null ? cli.parseDt : DateUtils.format(date, DateUtils.PARSE_DT);

        Map<String, String> variables = new HashMap<>();
        variables.put("dt", dt);
        variables.put("parseDt", parseDt);
        variables.put("tomorrowDt", DateUtils.format(date.plusDays(1), DateUtils.DT));
        variables.put("yesterdayDt", DateUtils.format(date.minusDays(1), DateUtils.DT));
        variables.put("tomorrowParseDt", DateUtils.format(date.plusDays(1), DateUtils.PARSE_DT));
        variables.put("yesterdayParseDt", DateUtils.format(date.minusDays(1), DateUtils.PARSE_DT));
        variables.put("toYear", DateUtils.format(date, DateUtils.YEAR));
        return variables;
    }

    public static class Cli {
        public String conf;
        public String dt;
        public String parseDt;
        public String variable;
        public String mode;
        public boolean help;

        public static Cli parse(String[] args) {
            Cli cli = new Cli();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "-h":
                    case "--help":
                        cli.help = true;
                        break;
                    case "-c":
                    case "--conf":
                        cli.conf = next(args, ++i, arg);
                        break;
                    case "-d":
                    case "--dt":
                        cli.dt = next(args, ++i, arg);
                        break;
                    case "-p":
                    case "--parseDt":
                        cli.parseDt = next(args, ++i, arg);
                        break;
                    case "-v":
                    case "--variable":
                        cli.variable = next(args, ++i, arg);
                        break;
                    case "-m":
                    case "--mode":
                        cli.mode = next(args, ++i, arg);
                        break;
                    default:
                        // flink run 会把 jar 之后的参数原样传进来，只认上面几个，其余忽略
                        break;
                }
            }
            return cli;
        }

        private static String next(String[] args, int index, String arg) {
            if (index >= args.length) {
                throw new IllegalArgumentException(arg + " 缺少参数值");
            }
            return args[index];
        }
    }
}
