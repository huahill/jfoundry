package io.huahill.jfoundry.autoconfigure.web;

import io.huahill.jfoundry.http.HttpLoggingFormat;
import io.huahill.jfoundry.http.HttpLoggingLevel;
import io.huahill.jfoundry.http.HttpLoggingPolicy;
import io.huahill.jfoundry.http.spring.client.HttpLoggingInterceptor;
import io.huahill.jfoundry.web.spring.client.HttpResponseException;
import io.huahill.jfoundry.web.spring.client.RestClientSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.http.client.ClientHttpRequestInterceptor;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class WebRestClientAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    RestClientAutoConfiguration.class,
                    WebRestClientAutoConfiguration.class));

    @Test
    void disablesLoggingByDefault() {
        contextRunner.run(context -> {
            assertThat(context.getBean(JfoundryWebProperties.class).getRestClient().getLogging().getLevel())
                    .isEqualTo(HttpLoggingLevel.NONE);
            assertThat(context.getBean(JfoundryWebProperties.class).getRestClient().getLogging().getFormat())
                    .isEqualTo(HttpLoggingFormat.HUMAN);
            RestClient.Builder builder = RestClient.builder();
            context.getBean(RestClientCustomizer.class).customize(builder);
            AtomicReference<List<ClientHttpRequestInterceptor>> interceptors = new AtomicReference<>();
            builder.requestInterceptors(value -> interceptors.set(List.copyOf(value)));
            assertThat(interceptors).hasValue(List.of());
        });
    }

    @Test
    void bindsConfiguredLoggingLevelAndAppliesItToRestClientBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=FULL")
                .run(context -> {
                    assertThat(context.getBean(JfoundryWebProperties.class).getRestClient().getLogging().getLevel())
                            .isEqualTo(HttpLoggingLevel.FULL);
                    var interceptor = configuredInterceptor(context);
                    assertThat(ReflectionTestUtils.getField(interceptor, "level")).isEqualTo(HttpLoggingLevel.FULL);
                    assertThat(ReflectionTestUtils.getField(interceptor, "format")).isEqualTo(HttpLoggingFormat.HUMAN);
                });
    }

    @Test
    void bindsConfiguredLoggingFormatToRestClientBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=HEADERS",
                        "jfoundry.web.rest-client.logging.format=INLINE")
                .run(context -> {
                    var interceptor = configuredInterceptor(context);
                    assertThat(ReflectionTestUtils.getField(interceptor, "level")).isEqualTo(HttpLoggingLevel.HEADERS);
                    assertThat(ReflectionTestUtils.getField(interceptor, "format")).isEqualTo(HttpLoggingFormat.INLINE);
                });
    }

    @Test
    void bindsDefaultAndConfiguredIncludedHeadersToRestClientBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=HEADERS")
                .run(context -> {
                    var interceptor = configuredInterceptor(context);
                    assertThat(context.getBean(JfoundryWebProperties.class).getRestClient().getLogging()
                            .getIncludedHeaders()).isEqualTo(HttpLoggingPolicy.DEFAULT_INCLUDED_HEADERS);
                    assertThat(ReflectionTestUtils.getField(interceptor, "includedHeaders"))
                            .isEqualTo(HttpLoggingPolicy.DEFAULT_INCLUDED_HEADERS);
                });
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=HEADERS",
                        "jfoundry.web.rest-client.logging.included-headers[0]=*")
                .run(context -> assertThat(ReflectionTestUtils.getField(configuredInterceptor(context),
                        "includedHeaders")).isEqualTo(java.util.List.of("*")));
    }

    @Test
    void bindsDefaultAndConfiguredMaxBodyBytesToRestClientBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=FULL")
                .run(context -> {
                    var interceptor = configuredInterceptor(context);
                    assertThat(context.getBean(JfoundryWebProperties.class).getRestClient().getLogging()
                            .getMaxBodyBytes()).isEqualTo(HttpLoggingPolicy.DEFAULT_MAX_BODY_BYTES);
                    assertThat(ReflectionTestUtils.getField(interceptor, "maxBodyBytes"))
                            .isEqualTo(HttpLoggingPolicy.DEFAULT_MAX_BODY_BYTES);
                });
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=FULL",
                        "jfoundry.web.rest-client.logging.max-body-bytes=16384")
                .run(context -> assertThat(ReflectionTestUtils.getField(configuredInterceptor(context),
                        "maxBodyBytes")).isEqualTo(16 * 1024));
    }

    @Test
    void rejectsBodyByteLimitsOutsideTheSupportedRange() {
        for (var invalid : new String[]{"0", "-1", "65537"}) {
            contextRunner
                    .withPropertyValues("jfoundry.web.rest-client.logging.level=FULL",
                            "jfoundry.web.rest-client.logging.max-body-bytes=" + invalid)
                    .run(context -> assertThat(context).hasFailed());
        }
    }

    @Test
    void appliesConfiguredLoggingLevelToBootManagedBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=HEADERS")
                .run(context -> assertThat(configuredInterceptor(context.getBean(RestClient.Builder.class)))
                        .extracting(interceptor -> ReflectionTestUtils.getField(interceptor, "level"))
                        .isEqualTo(HttpLoggingLevel.HEADERS));
    }

    @Test
    void disablesTheInterceptorWhenConfiguredAsNone() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=NONE")
                .run(context -> {
                    RestClient.Builder builder = RestClient.builder();
                    context.getBean(RestClientCustomizer.class).customize(builder);
                    AtomicReference<List<ClientHttpRequestInterceptor>> interceptors = new AtomicReference<>();
                    builder.requestInterceptors(value -> interceptors.set(List.copyOf(value)));

                    assertThat(interceptors).hasValue(List.of());
                });
    }

    @Test
    void keepsUserRestClientCustomizersAlongsideJfoundryCustomizer() {
        RestClientCustomizer userCustomizer = builder -> {
        };

        contextRunner
                .withBean(RestClientCustomizer.class, () -> userCustomizer)
                .run(context -> assertThat(context.getBeansOfType(RestClientCustomizer.class).values())
                        .contains(userCustomizer)
                        .hasSize(2));
    }

    @Test
    void doesNotShadowCallerDefaultStatusHandlersOnBootManagedBuilder() {
        contextRunner
                .withPropertyValues("jfoundry.web.rest-client.logging.level=BASIC")
                .run(context -> {
                    RestClient.Builder builder = context.getBean(RestClient.Builder.class);
                    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
                    builder.defaultStatusHandler(status -> status.value() == HttpStatus.NOT_FOUND.value(),
                            (request, response) -> {
                                throw new IllegalStateException("caller-404");
                            });
                    RestClientSupport.configure(builder);
                    RestClient client = builder.build();

                    server.expect(request -> assertThat(request.getURI()).hasToString("https://downstream.test/missing"))
                            .andRespond(withStatus(HttpStatus.NOT_FOUND).body("not found"));
                    server.expect(request -> assertThat(request.getURI()).hasToString("https://downstream.test/boom"))
                            .andRespond(withStatus(HttpStatus.BAD_GATEWAY).body("bad gateway"));

                    assertThatThrownBy(() -> client.get().uri("https://downstream.test/missing")
                            .retrieve().toBodilessEntity())
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("caller-404");
                    assertThatThrownBy(() -> client.get().uri("https://downstream.test/boom")
                            .retrieve().toBodilessEntity())
                            .isInstanceOfSatisfying(HttpResponseException.class, exception ->
                                    assertThat(exception.statusCode()).isEqualTo(HttpStatus.BAD_GATEWAY.value()));
                    server.verify();
                });
    }

    private static HttpLoggingInterceptor configuredInterceptor(
            org.springframework.context.ApplicationContext context) {
        return configuredInterceptor(context.getBean(RestClientCustomizer.class));
    }

    private static HttpLoggingInterceptor configuredInterceptor(RestClientCustomizer customizer) {
        RestClient.Builder builder = RestClient.builder();
        customizer.customize(builder);
        return configuredInterceptor(builder);
    }

    private static HttpLoggingInterceptor configuredInterceptor(RestClient.Builder builder) {
        AtomicReference<List<ClientHttpRequestInterceptor>> interceptors = new AtomicReference<>();
        builder.requestInterceptors(value -> interceptors.set(List.copyOf(value)));
        assertThat(interceptors.get()).singleElement().isInstanceOf(HttpLoggingInterceptor.class);
        return (HttpLoggingInterceptor) interceptors.get().getFirst();
    }
}
