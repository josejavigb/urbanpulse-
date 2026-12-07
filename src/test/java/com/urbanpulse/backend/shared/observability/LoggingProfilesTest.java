package com.urbanpulse.backend.shared.observability;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.bootstrap.DefaultBootstrapContext;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * show-sql y el formato de los logs según el perfil (spec shared/001, criterio 7). Se carga solo la configuración, sin
 * arrancar la aplicación ni reiniciar el sistema de logs, para no cambiar el formato del resto de los tests.
 */
class LoggingProfilesTest {

    @ParameterizedTest(name = "perfiles [{0}] y LOGGING_STRUCTURED_FORMAT_CONSOLE [{1}]: show-sql {2}, formato [{3}]")
    @CsvSource(delimiter = '|', value = {
            "        |     | false |    ",
            "dev     |     | true  |    ",
            "perf    |     | false | ecs",
            "dev,perf|     | false | ecs",
            "dev     | ecs | true  | ecs",
    })
    void showSqlAndLogFormat_dependOnTheProfile(String profiles, String formatVariable, boolean showSql,
                                                String format) {
        // given
        StandardEnvironment environment = new StandardEnvironment();
        if (formatVariable != null) {
            environment.getPropertySources().addFirst(new MapPropertySource("variables",
                    Map.of("LOGGING_STRUCTURED_FORMAT_CONSOLE", formatVariable)));
        }

        // when
        ConfigDataEnvironmentPostProcessor.applyTo(environment, new DefaultResourceLoader(),
                new DefaultBootstrapContext(), profiles == null ? new String[0] : profiles.split(","));

        // then
        assertThat(environment.getProperty("spring.jpa.show-sql", Boolean.class)).isEqualTo(showSql);
        assertThat(environment.getProperty("logging.structured.format.console", ""))
                .isEqualTo(format == null ? "" : format);
    }
}
