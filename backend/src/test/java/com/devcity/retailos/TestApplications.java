package com.devcity.retailos;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.MetadataReaderFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Starts the whole application against a test database, for tests that need to stop and start it or
 * run two instances at once (CORE-12, CORE-13). Without a web server. Only the test's own probe is
 * added: other tests' {@code @TestConfiguration} classes are left out of the component scan, as
 * {@code @SpringBootTest} does.
 */
public final class TestApplications {

  private TestApplications() {}

  public static ConfigurableApplicationContext start(
      PostgreSQLContainer postgres, Class<?> probe, String... properties) {
    List<String> all = new ArrayList<>();
    all.add("spring.datasource.url=" + postgres.getJdbcUrl());
    all.add("spring.datasource.username=" + postgres.getUsername());
    all.add("spring.datasource.password=" + postgres.getPassword());
    all.addAll(List.of(properties));
    return new SpringApplicationBuilder(RetailOsApplication.class, probe)
        .web(WebApplicationType.NONE)
        .initializers(context ->
            context
                .getBeanFactory()
                .registerSingleton("excludeTestConfigurations", new ExcludeTestConfigurations()))
        // As command-line arguments: they win over application*.yml, as a test's settings must.
        // SpringApplicationBuilder.properties() would lose to them.
        .run(all.stream().map(property -> "--" + property).toArray(String[]::new));
  }

  /** Leaves {@code @TestConfiguration} classes out of the scan; the probe is added by name. */
  static final class ExcludeTestConfigurations extends TypeExcludeFilter {

    @Override
    public boolean match(MetadataReader reader, MetadataReaderFactory factory) {
      return reader.getAnnotationMetadata().hasAnnotation(TestConfiguration.class.getName());
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof ExcludeTestConfigurations;
    }

    @Override
    public int hashCode() {
      return ExcludeTestConfigurations.class.hashCode();
    }
  }
}
