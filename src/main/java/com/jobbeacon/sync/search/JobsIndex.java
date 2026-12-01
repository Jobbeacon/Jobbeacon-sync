package com.jobbeacon.sync.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.elasticsearch._types.mapping.TypeMapping;
import co.elastic.clients.elasticsearch.indices.ExistsRequest;
import co.elastic.clients.elasticsearch.indices.IndexSettings;
import co.elastic.clients.util.ObjectBuilder;

import java.io.IOException;

public final class JobsIndex {

    private JobsIndex() {
    }

    public static void create(ElasticsearchClient client, String index) throws IOException {
        client.indices().create(request -> request
                .index(index)
                .settings(JobsIndex::settings)
                .mappings(JobsIndex::mappings));
    }

    /**
     * How deep from/size paging may go (Elasticsearch default 10,000). The index has one shard and
     * tens of thousands of jobs, so paging this deep stays cheap. Must match the BE and FE limits.
     */
    public static final int MAX_RESULT_WINDOW = 100_000;

    public static void applyDynamicSettings(ElasticsearchClient client, String index) throws IOException {
        client.indices().putSettings(request -> request
                .index(index)
                .settings(settings -> settings.maxResultWindow(MAX_RESULT_WINDOW)));
    }

    /**
     * Adds fields introduced after an index was created. Elasticsearch accepts new fields on a live index,
     * so this needs no rebuild; it must run before the BE writes documents that carry them, or Elasticsearch
     * guesses their type (a plain object instead of nested, floats instead of geo_point).
     */
    public static void applyNewFields(ElasticsearchClient client, String index) throws IOException {
        client.indices().putMapping(request -> request
                .index(index)
                .properties("places", JobsIndex::places));
    }

    /**
     * Map pins of a job, one per ward (or per province when the posting names only the province). Nested, so a
     * filter on the box or on one pin matches the place itself, not a mix of the job's places.
     */
    private static ObjectBuilder<Property> places(Property.Builder property) {
        return property.nested(nested -> nested
                .properties("key", field -> field.keyword(keyword -> keyword))
                .properties("ward_id", field -> field.keyword(keyword -> keyword))
                .properties("ward_name", field -> field.keyword(keyword -> keyword.index(false)))
                .properties("province_id", field -> field.keyword(keyword -> keyword))
                .properties("province_name", field -> field.keyword(keyword -> keyword.index(false)))
                .properties("location", field -> field.geoPoint(geo -> geo))
                .properties("precision", field -> field.keyword(keyword -> keyword)));
    }

    public static boolean exists(ElasticsearchClient client, String name) throws IOException {
        return client.indices().exists(ExistsRequest.of(request -> request.index(name))).value();
    }

    static ObjectBuilder<IndexSettings> settings(IndexSettings.Builder settings) {
        return settings
                .numberOfShards("1")
                .numberOfReplicas("0")
                .maxResultWindow(MAX_RESULT_WINDOW)
                .analysis(analysis -> analysis
                        .filter("vi_synonyms", filter -> filter.definition(definition -> definition
                                .synonymGraph(synonyms -> synonyms.synonymsSet(JobSynonyms.SET_ID).updateable(true))))
                        .analyzer("vi_text", analyzer -> analyzer
                                .custom(custom -> custom.tokenizer("standard").filter("lowercase", "asciifolding")))
                        .analyzer("vi_search", analyzer -> analyzer
                                .custom(custom -> custom.tokenizer("standard")
                                        .filter("lowercase", "asciifolding", "vi_synonyms"))));
    }

    static ObjectBuilder<TypeMapping> mappings(TypeMapping.Builder mappings) {
        return mappings
                .properties("title", property -> property.text(text -> text.analyzer("vi_text").searchAnalyzer("vi_search")
                        .fields("keyword", field -> field.keyword(keyword -> keyword.ignoreAbove(256)))
                        .fields("suggest", field -> field.searchAsYouType(suggest -> suggest.analyzer("vi_text")))))
                .properties("title_key", property -> property.keyword(keyword -> keyword))
                .properties("description", property -> property.text(text -> text.analyzer("vi_text")))
                .properties("benefits", property -> property.text(text -> text.analyzer("vi_text")))
                .properties("company_id", property -> property.keyword(keyword -> keyword))
                .properties("company_name", property -> property.text(text -> text.analyzer("vi_text")
                        .fields("keyword", field -> field.keyword(keyword -> keyword))
                        .fields("suggest", field -> field.searchAsYouType(suggest -> suggest.analyzer("vi_text")))))
                .properties("company_logo_url", property -> property.keyword(keyword -> keyword.index(false)))
                .properties("skills", property -> property.object(object -> object
                        .properties("id", field -> field.keyword(keyword -> keyword))
                        .properties("name", field -> field.text(text -> text.analyzer("vi_text").searchAnalyzer("vi_search")))))
                .properties("categories", property -> property.object(object -> object
                        .properties("id", field -> field.keyword(keyword -> keyword))
                        .properties("name", field -> field.text(text -> text.analyzer("vi_text")))))
                .properties("locations", property -> property.text(text -> text.analyzer("vi_text")))
                .properties("province_ids", property -> property.keyword(keyword -> keyword))
                .properties("province_names", property -> property.text(text -> text.analyzer("vi_text")))
                .properties("employment_type", property -> property.keyword(keyword -> keyword))
                .properties("experience_months", property -> property.integer(number -> number))
                .properties("min_salary", property -> property.long_(number -> number))
                .properties("max_salary", property -> property.long_(number -> number))
                .properties("currency", property -> property.keyword(keyword -> keyword))
                .properties("salary_period", property -> property.keyword(keyword -> keyword))
                .properties("posted_date", property -> property.date(date -> date))
                .properties("expired_date", property -> property.date(date -> date))
                .properties("sources", property -> property.object(object -> object
                        .properties("domain", field -> field.keyword(keyword -> keyword))
                        .properties("job_url", field -> field.keyword(keyword -> keyword.index(false)))))
                .properties("places", JobsIndex::places);
    }
}
