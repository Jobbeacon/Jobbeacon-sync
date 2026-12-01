package com.jobbeacon.sync.search;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.synonyms.SynonymRule;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JobSynonyms {

    public static final String SET_ID = "jobs-synonyms";
    static final String RESOURCE = "search/synonyms_vi_en.txt";

    private static final Logger log = LoggerFactory.getLogger(JobSynonyms.class);
    private static final Pattern QID = Pattern.compile("\\bQ\\d+\\b");

    private JobSynonyms() {
    }

    public static void ensure(ElasticsearchClient client) throws IOException {
        List<SynonymRule> rules = load();
        client.synonyms().putSynonym(request -> request.id(SET_ID).synonymsSet(rules));
        log.info("Synonyms set {} updated with {} rules", SET_ID, rules.size());
    }

    static List<SynonymRule> load() throws IOException {
        InputStream stream = JobSynonyms.class.getClassLoader().getResourceAsStream(RESOURCE);
        if (stream == null) {
            log.warn("Synonyms file {} not found, using an empty synonyms set", RESOURCE);
            return List.of();
        }
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return parse(reader);
        }
    }

    static List<SynonymRule> parse(Reader source) throws IOException {
        List<SynonymRule> rules = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        BufferedReader reader = new BufferedReader(source);
        String line;
        int lineNumber = 0;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            int hash = line.indexOf('#');
            String synonyms = (hash >= 0 ? line.substring(0, hash) : line).strip();
            if (synonyms.isEmpty()) {
                continue;
            }
            String id = ruleId(hash >= 0 ? line.substring(hash) : "", lineNumber, ids);
            rules.add(SynonymRule.of(rule -> rule.id(id).synonyms(synonyms)));
        }
        return rules;
    }

    private static String ruleId(String comment, int lineNumber, Set<String> used) {
        Matcher matcher = QID.matcher(comment);
        String id = matcher.find() ? matcher.group() : "line-" + lineNumber;
        if (!used.add(id)) {
            id = id + "-" + lineNumber;
            used.add(id);
        }
        return id;
    }
}
