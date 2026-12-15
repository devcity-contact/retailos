package com.devcity.retailos.platform.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * AUTN-13: an e-mail goes over SMTP to Mailpit, the server the local stack uses, in the recipient's
 * language and UTF-8; and a mail server that can't be reached fails without naming the address.
 */
@Testcontainers
class SmtpMailSenderIT {

  @Container
  static GenericContainer<?> mailpit =
      new GenericContainer<>("axllent/mailpit:v1.34.0")
          .withExposedPorts(1025, 8025)
          .waitingFor(Wait.forHttp("/readyz").forPort(8025));

  static final JsonMapper JSON = JsonMapper.builder().build();

  static SmtpMailSender sender(int port) {
    JavaMailSenderImpl smtp = new JavaMailSenderImpl();
    smtp.setHost(mailpit.getHost());
    smtp.setPort(port);
    smtp.setDefaultEncoding("UTF-8");
    smtp.getJavaMailProperties().put("mail.smtp.connectiontimeout", "5000");
    return new SmtpMailSender(smtp, MailTest.messages(), "RetailOS <no-reply@retailos.test>");
  }

  @Test
  void aTamilEmailArrivesAsWritten() throws Exception {
    sender(mailpit.getMappedPort(1025))
        .send(new Mail("kumari@shop.test", Locale.forLanguageTag("ta"), "delivery-check", "CI"));

    JsonNode list = api("/api/v1/messages");
    JsonNode summary = list.get("messages").get(0);
    assertThat(summary.get("Subject").asString()).isEqualTo("RetailOS மின்னஞ்சல் சோதனை");
    assertThat(summary.get("To").get(0).get("Address").asString()).isEqualTo("kumari@shop.test");
    assertThat(summary.get("From").get("Address").asString()).isEqualTo("no-reply@retailos.test");

    String id = summary.get("ID").asString();
    assertThat(api("/api/v1/message/" + id).get("Text").asString())
        .contains("RetailOS (CI)")
        .contains("DevCity வழங்கும் RetailOS");
    assertThat(api("/api/v1/message/" + id + "/headers").get("Content-Language").get(0).asString())
        .isEqualTo("ta");
  }

  @Test
  void aServerThatCantBeReachedFailsWithoutNamingTheAddress() {
    SmtpMailSender nowhere = sender(1);

    assertThatThrownBy(
            () -> nowhere.send(new Mail("nimal@shop.test", Locale.ENGLISH, "delivery-check", "CI")))
        .isInstanceOf(MailNotSentException.class)
        .hasMessageContaining("delivery-check")
        .hasMessageNotContaining("nimal");
  }

  static JsonNode api(String path) throws Exception {
    URI uri = URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + path);
    try (HttpClient client = HttpClient.newHttpClient()) {
      return JSON.readTree(
          client
              .send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString())
              .body());
    }
  }
}
