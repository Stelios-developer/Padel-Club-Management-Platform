package club.padel.common.events;

import org.springframework.amqp.core.*;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class MessagingConfiguration {
  public static final String EXCHANGE = "padel.events";

  @Bean
  Declarables topology() {
    var exchange = new TopicExchange(EXCHANGE, true, false);
    var dead = new DirectExchange("padel.dead", true, false);
    var queue =
        QueueBuilder.durable("padel.notifications")
            .deadLetterExchange("padel.dead")
            .deadLetterRoutingKey("notifications")
            .build();
    var dlq = new Queue("padel.notifications.dead", true);
    // Declared by every service, so that an event sent before the booking service starts waits
    // here.
    var bookings =
        QueueBuilder.durable("padel.bookings")
            .deadLetterExchange("padel.dead")
            .deadLetterRoutingKey("bookings")
            .build();
    var deadBookings = new Queue("padel.bookings.dead", true);
    return new Declarables(
        exchange,
        dead,
        queue,
        dlq,
        bookings,
        deadBookings,
        BindingBuilder.bind(queue).to(exchange).with("#"),
        BindingBuilder.bind(dlq).to(dead).with("notifications"),
        BindingBuilder.bind(bookings).to(exchange).with("subscription.cancelled"),
        BindingBuilder.bind(deadBookings).to(dead).with("bookings"));
  }
}
