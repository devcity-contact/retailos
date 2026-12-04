package com.devcity.retailos.platform.i18n;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

/** Picks each request's language from its {@code Accept-Language} header (SET-14). */
@Configuration(proxyBeanMethods = false)
public class LanguageConfiguration {

  /**
   * Only English, Sinhala and Tamil: a regional tag such as {@code si-LK} matches its language, the
   * client's order of preference is respected, and anything else gets English. Named {@code
   * localeResolver} so Spring MVC uses it instead of its default.
   */
  @Bean(DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
  public LocaleResolver localeResolver() {
    AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
    resolver.setSupportedLocales(Languages.SUPPORTED);
    resolver.setDefaultLocale(Languages.DEFAULT);
    return resolver;
  }
}
