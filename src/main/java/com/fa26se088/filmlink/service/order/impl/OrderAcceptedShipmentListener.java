package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.delivery.ContactAddress;
import com.fa26se088.filmlink.dto.delivery.request.CreateOrderShipmentCommand;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentFeePayer;
import com.fa26se088.filmlink.entity.delivery.enums.ShippingType;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.order.event.OrderAcceptedEvent;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * UC21: lắng nghe {@link OrderAcceptedEvent} sau khi commit để tạo vận đơn chiều {@code TO_LAB} cho
 * các đơn {@code PICKUP} hoặc {@code PARCEL_SHIPPING}. Nằm ở domain {@code order} (tầng 3) và gọi
 * xuống {@link ShipmentService} (tầng 2) đúng hướng phân tầng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderAcceptedShipmentListener {

  private final ServiceOrderRepository serviceOrderRepository;
  private final FilmLabService filmLabService;
  private final ShipmentService shipmentService;
  private final NamedParameterJdbcTemplate jdbc;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onOrderAccepted(OrderAcceptedEvent event) {
    if (event.filmHandoverMethod() != FilmHandoverMethod.PICKUP
        && event.filmHandoverMethod() != FilmHandoverMethod.PARCEL_SHIPPING) {
      return;
    }

    ServiceOrder order = serviceOrderRepository.findById(event.serviceOrderId()).orElse(null);
    if (order == null) {
      return;
    }
    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    FilmLabBriefResponse brief =
        filmLabService.getLabBriefs(List.of(order.getFilmLabId())).stream()
            .findFirst()
            .orElse(null);
    List<String> phones =
        jdbc.queryForList(
            "SELECT contact_phone FROM film_labs WHERE id = :id",
            new MapSqlParameterSource("id", order.getFilmLabId()),
            String.class);
    String labPhone = phones.isEmpty() ? "0000000000" : phones.getFirst();

    ShippingType shippingType =
        event.filmHandoverMethod() == FilmHandoverMethod.PICKUP
            ? ShippingType.PICKUP
            : ShippingType.PARCEL_SHIPPING;

    ContactAddress sender =
        new ContactAddress(
            "Photographer #" + order.getPhotographerAccountId(),
            order.getCustomerPhone(),
            order.getCustomerAddressLine(),
            null,
            order.getCustomerDistrict(),
            order.getCustomerProvince());
    ContactAddress receiver =
        new ContactAddress(
            lab.labName(),
            labPhone,
            brief != null ? brief.addressLine() : "Tại Film Lab",
            null,
            brief != null ? brief.district() : "N/A",
            brief != null ? brief.province() : "N/A");

    CreateOrderShipmentCommand command =
        new CreateOrderShipmentCommand(
            order.getId(),
            order.getOrderCode(),
            order.getFilmLabId(),
            order.getPhotographerAccountId(),
            lab.ownerAccountId(),
            ShipmentDirection.TO_LAB,
            shippingType,
            sender,
            receiver,
            order.getEstimatedTotalVnd() != null ? order.getEstimatedTotalVnd() : 0L,
            ShipmentFeePayer.PHOTOGRAPHER);

    try {
      shipmentService.createOrderShipment(command);
    } catch (RuntimeException ex) {
      log.error(
          "Không thể khởi tạo vận đơn TO_LAB cho đơn {}: {}",
          order.getOrderCode(),
          ex.getMessage(),
          ex);
    }
  }
}
