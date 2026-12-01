package com.jobbeacon.sync.search;

import co.elastic.clients.elasticsearch._types.mapping.Property;
import co.elastic.clients.elasticsearch._types.mapping.TextProperty;
import co.elastic.clients.elasticsearch._types.analysis.CustomAnalyzer;
import co.elastic.clients.elasticsearch._types.analysis.SynonymGraphTokenFilter;
import co.elastic.clients.elasticsearch._types.mapping.TypeMapping;
import co.elastic.clients.elasticsearch.indices.IndexSettings;
import co.elastic.clients.elasticsearch.indices.IndexSettingsAnalysis;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JobsIndexTest {

    private final Map<String, Property> properties = TypeMapping.of(JobsIndex::mappings).properties();

    @Test
    void titleHasKeywordAndSuggestSubFields() {
        TextProperty title = properties.get("title").text();

        assertThat(title.analyzer()).isEqualTo("vi_text");
        assertThat(title.searchAnalyzer()).isEqualTo("vi_search");
        assertThat(title.fields().get("keyword").isKeyword()).isTrue();
        assertThat(title.fields().get("keyword").keyword().ignoreAbove()).isEqualTo(256);
        assertThat(title.fields().get("suggest").isSearchAsYouType()).isTrue();
        assertThat(title.fields().get("suggest").searchAsYouType().analyzer()).isEqualTo("vi_text");
    }

    @Test
    void titleKeyIsKeyword() {
        assertThat(properties.get("title_key").isKeyword()).isTrue();
    }

    @Test
    void companyNameHasKeywordAndSuggestSubFields() {
        TextProperty companyName = properties.get("company_name").text();

        assertThat(companyName.analyzer()).isEqualTo("vi_text");
        assertThat(companyName.fields().get("keyword").isKeyword()).isTrue();
        assertThat(companyName.fields().get("suggest").isSearchAsYouType()).isTrue();
        assertThat(companyName.fields().get("suggest").searchAsYouType().analyzer()).isEqualTo("vi_text");
    }

    @Test
    void keepsExistingFields() {
        assertThat(properties).containsKeys(
                "description", "benefits", "company_id", "company_logo_url", "skills", "categories",
                "locations", "province_ids", "province_names", "employment_type", "experience_months",
                "min_salary", "max_salary", "currency", "salary_period", "posted_date", "expired_date", "sources");
        assertThat(properties.get("posted_date").isDate()).isTrue();
        assertThat(properties.get("max_salary").isLong()).isTrue();
    }

    @Test
    void descriptionIndexOnlyAndSkillNameSearchWithSynonyms() {
        TextProperty description = properties.get("description").text();
        TextProperty skillName = properties.get("skills").object().properties().get("name").text();

        assertThat(description.analyzer()).isEqualTo("vi_text");
        assertThat(description.searchAnalyzer()).isNull();
        assertThat(skillName.analyzer()).isEqualTo("vi_text");
        assertThat(skillName.searchAnalyzer()).isEqualTo("vi_search");
    }

    @Test
    void suggestAndCompanyNameDoNotUseSynonyms() {
        TextProperty companyName = properties.get("company_name").text();
        TextProperty title = properties.get("title").text();

        assertThat(companyName.searchAnalyzer()).isNull();
        assertThat(title.fields().get("suggest").searchAsYouType().searchAnalyzer()).isNull();
    }

    @Test
    void viSearchAnalyzerUsesUpdateableSynonymsSet() {
        IndexSettingsAnalysis analysis = IndexSettings.of(JobsIndex::settings).analysis();

        SynonymGraphTokenFilter filter = analysis.filter().get("vi_synonyms").definition().synonymGraph();
        assertThat(filter.synonymsSet()).isEqualTo(JobSynonyms.SET_ID);
        assertThat(filter.updateable()).isTrue();

        CustomAnalyzer viSearch = analysis.analyzer().get("vi_search").custom();
        assertThat(viSearch.tokenizer()).isEqualTo("standard");
        assertThat(viSearch.filter()).containsExactly("lowercase", "asciifolding", "vi_synonyms");

        CustomAnalyzer viText = analysis.analyzer().get("vi_text").custom();
        assertThat(viText.filter()).containsExactly("lowercase", "asciifolding");
    }
}
