package com.voidkey.backend.it;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Finding #3, happy path against a REAL Elasticsearch: a committed submission becomes
 * searchable through the owner's search endpoint. (The failure paths are covered with a
 * mock in FormSubmissionIntegrationTest, where failures can be injected on demand.)
 */
class SearchIndexingElasticsearchIntegrationTest extends AbstractIntegrationTest {

    // Same image as docker-compose.yml. Security off: ES 8 otherwise requires TLS + auth,
    // which is irrelevant to what this test checks.
    static final ElasticsearchContainer ELASTICSEARCH =
            new ElasticsearchContainer("docker.elastic.co/elasticsearch/elasticsearch:8.13.4")
                    .withEnv("xpack.security.enabled", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m");

    @DynamicPropertySource
    static void elasticsearchProperties(DynamicPropertyRegistry registry) {
        ELASTICSEARCH.start();
        registry.add("spring.elasticsearch.uris", () -> "http://" + ELASTICSEARCH.getHttpHostAddress());
    }

    @Test
    @DisplayName("#3 A committed answer becomes searchable in Elasticsearch")
    void committedAnswerIsSearchable() throws Exception {
        String owner = api.signupFreshUser();
        long form = api.createForm(owner, "Search me");
        long q = api.addQuestion(owner, form, "PARAGRAPH", "Feedback", false);
        api.publish(owner, form);

        ApiClient.expect(200, api.submit(form, Map.of(q, "The canteen samosas were cold")));

        // Elasticsearch is near-real-time: a new document becomes visible to search after
        // the next index refresh (about 1s by default), so poll briefly instead of sleeping.
        Instant deadline = Instant.now().plus(Duration.ofSeconds(15));
        ApiClient.Response r;
        do {
            r = api.get("/api/forms/" + form + "/responses/search?q=samosas", owner);
            if (r.status() == 200 && r.body().size() > 0) break;
            Thread.sleep(250);
        } while (Instant.now().isBefore(deadline));

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().size()).isEqualTo(1);
        assertThat(r.body().get(0).get("value").asText()).isEqualTo("The canteen samosas were cold");
    }
}
