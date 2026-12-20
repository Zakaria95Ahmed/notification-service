package com.example.notificationservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class MailPropertiesTests {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
            .withPropertyValues(
                    "EMAIL_USERNAME=noreply@novabank.test",
                    "EMAIL_APP_PASSWORD=dummy-test-app-password"
            )
            .withInitializer(context -> {
                try {
                    context.getEnvironment().getPropertySources().addLast(
                            new ResourcePropertySource("classpath:application.properties")
                    );
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });

    @Test
    void mailSenderBindsHostPortAndExplicitSmtpTimeoutsFromApplicationProperties() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(JavaMailSenderImpl.class);

            JavaMailSenderImpl sender = context.getBean(JavaMailSenderImpl.class);
            assertThat(sender.getHost()).isEqualTo("smtp.gmail.com");
            assertThat(sender.getPort()).isEqualTo(587);

            Properties javaMailProps = sender.getJavaMailProperties();
            assertThat(javaMailProps.getProperty("mail.smtp.auth")).isEqualTo("true");
            assertThat(javaMailProps.getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
            assertThat(javaMailProps.getProperty("mail.smtp.connectiontimeout")).isEqualTo("5000");
            assertThat(javaMailProps.getProperty("mail.smtp.timeout")).isEqualTo("5000");
            assertThat(javaMailProps.getProperty("mail.smtp.writetimeout")).isEqualTo("5000");
        });
    }
}