package com.muzimin.flink;

import com.muzimin.flink.configuration.Configuration;
import com.muzimin.flink.configuration.ConfigurationParser;
import com.muzimin.flink.job.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 提交入口。打好的 jar 提交方式：
 * <pre>
 * flink run -c com.muzimin.flink.Application muzimin-flink.jar -c job.yaml -d 20240101
 * </pre>
 */
public class Application {

    private static final Logger LOG = LoggerFactory.getLogger(Application.class);

    public static void main(String[] args) throws Exception {
        if (args == null || args.length == 0) {
            System.out.println("MUZIMIN FLINK LOG | 未传入参数，使用 -h 查看用法");
        }
        Configuration configuration = ConfigurationParser.parse(args);
        Job.submit(configuration);
        LOG.info("MUZIMIN FLINK LOG | 任务已提交：{}", configuration.appName);
    }
}
