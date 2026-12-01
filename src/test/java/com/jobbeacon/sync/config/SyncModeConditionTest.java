package com.jobbeacon.sync.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobbeacon.sync.engine.DebeziumEngineRunner;
import com.jobbeacon.sync.engine.SyncMetrics;
import com.jobbeacon.sync.search.ElasticsearchIndexWriter;
import com.jobbeacon.sync.search.JobIndexInitializer;
import com.jobbeacon.sync.search.JobIndexRebuildRunner;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class SyncModeConditionTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(SyncProperties.class, SyncProperties::new)
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withBean(ElasticsearchClient.class, () -> mock(ElasticsearchClient.class))
            .withBean(ElasticsearchIndexWriter.class, () -> mock(ElasticsearchIndexWriter.class))
            .withBean(JobIndexInitializer.class, () -> mock(JobIndexInitializer.class))
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(SyncMetrics.class, () -> mock(SyncMetrics.class))
            .withUserConfiguration(JobIndexRebuildRunner.class, DebeziumEngineRunner.class);

    @Test
    void streamsWhenModeIsMissing() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(DebeziumEngineRunner.class);
            assertThat(context).doesNotHaveBean(JobIndexRebuildRunner.class);
        });
    }

    @Test
    void streamsWhenModeIsStream() {
        runner.withPropertyValues("sync.mode=stream").run(context -> {
            assertThat(context).hasSingleBean(DebeziumEngineRunner.class);
            assertThat(context).doesNotHaveBean(JobIndexRebuildRunner.class);
        });
    }

    @Test
    void rebuildsWhenModeIsRebuild() {
        runner.withPropertyValues("sync.mode=rebuild").run(context -> {
            assertThat(context).hasSingleBean(JobIndexRebuildRunner.class);
            assertThat(context).doesNotHaveBean(DebeziumEngineRunner.class);
        });
    }
}
