package com.muzimin.flink;

import com.muzimin.flink.configuration.Configuration;
import com.muzimin.flink.configuration.ConfigurationParser;
import com.muzimin.flink.job.Job;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class JobTest {

    private static Configuration load() {
        return ConfigurationParser.parse(new String[]{
                "-c", "src/test/resources/job-test.yaml", "-d", "20240101"});
    }

    @Test
    public void parseConfiguration() {
        Configuration configuration = load();

        assertEquals("muzimin-flink-test", configuration.appName);
        assertEquals("batch", configuration.env.mode);
        assertEquals(2, configuration.tables.size());

        Configuration.Table source = configuration.tables.get("source_table");
        assertTrue(source.schema.contains("id INT"));
        assertEquals("datagen", String.valueOf(source.options.get("connector")));

        // yaml 里 variables 定义的 ${minId} 必须被替换掉
        assertEquals("SELECT id, name FROM source_table WHERE id > 0",
                configuration.steps.get(0).sql);

        // 内置时间变量
        assertEquals("20240101", configuration.variables.get("dt"));
        assertEquals("2024-01-01", configuration.variables.get("parseDt"));
        assertEquals("20231231", configuration.variables.get("yesterdayDt"));
    }

    @Test
    public void renderOptions() {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("connector", "kafka");
        options.put("topic", "it's");
        assertEquals("'connector' = 'kafka', 'topic' = 'it\\'s'", Job.renderOptions(options));
        assertEquals("", Job.renderOptions(null));
    }

    @Test
    public void stripLeadingComments() {
        assertEquals("INSERT INTO t SELECT 1",
                Job.stripLeadingComments("  -- 注释\n /* 块注释 */ INSERT INTO t SELECT 1"));
        assertEquals("", Job.stripLeadingComments("-- 只有注释"));
    }

    @Test
    public void submitDatagenToPrint() throws Exception {
        Configuration configuration = load();
        assertNotNull(configuration.outputs);
        // 真正把 datagen -> view -> print 跑一遍，SQL 拼错会在这里失败
        Job.submit(configuration);
    }
}
