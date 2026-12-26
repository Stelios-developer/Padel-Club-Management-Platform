package club.padel.booking.bookings;

import club.padel.common.clients.Models.ClubEvent;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** A cancelled subscription takes its upcoming bookings with it, also after an outage. */
@Component
public class SubscriptionListener {
  private final BookingService service;
  private final JsonMapper mapper;

  public SubscriptionListener(BookingService service, JsonMapper mapper) {
    this.service = service;
    this.mapper = mapper;
  }

  @RabbitListener(queues = "padel.bookings")
  public void receive(Message message) {
    var event = mapper.readValue(message.getBody(), ClubEvent.class);
    // Reception may keep the bookings, for example to change the plan.
    if (event.ended() != null) service.subscriptionEnded(event);
  }
}
