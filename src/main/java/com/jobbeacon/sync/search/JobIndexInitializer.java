package com.jobbeacon.sync.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import com.jobbeacon.sync.config.SyncProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;

@Component
public class JobIndexInitializer {

    private static final Logger log = LoggerFactory.getLogger(JobIndexInitializer.class);

    private final ElasticsearchClient elasticsearchClient;
    private final SyncProperties properties;

    public JobIndexInitializer(ElasticsearchClient elasticsearchClient, SyncProperties properties) {
        this.elasticsearchClient = elasticsearchClient;
        this.properties = properties;
    }

    public void ensureAlias() throws IOException {
        JobSynonyms.ensure(elasticsearchClient);
        String alias = properties.getElasticsearch().getIndex();
        if (JobsIndex.exists(elasticsearchClient, alias)) {
            // Dynamic setting: brings indexes created before it was added up to date without a rebuild.
            JobsIndex.applyDynamicSettings(elasticsearchClient, alias);
            try {
                JobsIndex.applyNewFields(elasticsearchClient, alias);
            } catch (ElasticsearchException exception) {
                // A field Elasticsearch already guessed a type for cannot be remapped. Keep streaming;
                // map features stay broken until the index is rebuilt (SYNC_MODE=rebuild).
                log.error("Cannot add new fields to '{}', rebuild the index: {}", alias, exception.getMessage());
            }
            return;
        }
        String firstIndex = alias + "-v1";
        if (!JobsIndex.exists(elasticsearchClient, firstIndex)) {
            JobsIndex.create(elasticsearchClient, firstIndex);
        }
        elasticsearchClient.indices().putAlias(request -> request.index(firstIndex).name(alias).isWriteIndex(true));
    }
}
