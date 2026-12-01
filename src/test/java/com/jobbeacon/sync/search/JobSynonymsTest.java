package com.jobbeacon.sync.search;

import co.elastic.clients.elasticsearch.synonyms.SynonymRule;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class JobSynonymsTest {

    @Test
    void skipsCommentsAndBlankLines() throws IOException {
        List<SynonymRule> rules = JobSynonyms.parse(new StringReader("""
                # header: source Wikidata CC0

                lap trinh vien, developer, programmer  # Q5482740
                ke toan, accountant
                """));

        assertThat(rules).extracting(SynonymRule::synonyms)
                .containsExactly("lap trinh vien, developer, programmer", "ke toan, accountant");
    }

    @Test
    void usesQidFromCommentOrLineNumberAsId() throws IOException {
        List<SynonymRule> rules = JobSynonyms.parse(new StringReader("""
                # header
                a, b # Q1
                c, d
                e, f # Q1
                """));

        assertThat(rules).extracting(SynonymRule::id).containsExactly("Q1", "line-3", "Q1-4");
    }
}
