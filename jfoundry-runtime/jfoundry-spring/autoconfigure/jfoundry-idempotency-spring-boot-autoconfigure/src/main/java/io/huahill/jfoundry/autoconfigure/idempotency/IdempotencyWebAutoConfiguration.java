package io.huahill.jfoundry.autoconfigure.idempotency;

import io.huahill.jfoundry.problem.ProblemMapper;
import io.huahill.jfoundry.problem.ProblemMessageResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/// Registers {@link IdempotencyProblemMapper} with JFoundry's RFC 9457 Problem Details stack when {@code jfoundry-web} is present.
@AutoConfiguration(beforeName = "io.huahill.jfoundry.autoconfigure.webmvc.WebMvcProblemDetailAutoConfiguration")
@ConditionalOnClass(ProblemMapper.class)
public class IdempotencyWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(IdempotencyProblemMapper.class)
    public IdempotencyProblemMapper idempotencyProblemMapper(ObjectProvider<MessageSource> messageSourceProvider) {
        List<ProblemMessageResolver> resolvers = new ArrayList<>();
        MessageSource source = messageSourceProvider.getIfAvailable();
        if (source != null) {
            resolvers.add((code, locale, args) -> resolveFromMessageSource(source, code, locale, args));
        }
        resolvers.add(ProblemMessageResolver.framework());
        ProblemMessageResolver resolver = ProblemMessageResolver.composite(
                resolvers.toArray(ProblemMessageResolver[]::new));
        return new IdempotencyProblemMapper(resolver, LocaleContextHolder::getLocale);
    }

    private static Optional<String> resolveFromMessageSource(MessageSource source, String code,
                                                             Locale locale, List<Object> args) {
        try {
            String message = source.getMessage(code, args.toArray(), locale);
            return Optional.ofNullable(message);
        } catch (NoSuchMessageException ignored) {
            return Optional.empty();
        }
    }
}
