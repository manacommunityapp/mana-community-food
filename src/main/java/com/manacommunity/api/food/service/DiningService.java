package com.manacommunity.api.food.service;

import com.manacommunity.common.exception.ResourceNotFoundException;
import com.manacommunity.common.security.TenantAccessGuard;
import com.manacommunity.common.user.security.UserPrincipal;
import com.manacommunity.api.food.model.DiningEvent;
import com.manacommunity.api.food.model.DiningReservation;
import com.manacommunity.api.food.repository.DiningEventRepository;
import com.manacommunity.api.food.repository.DiningReservationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class DiningService {

    private final DiningEventRepository eventRepository;
    private final DiningReservationRepository reservationRepository;

    public Page<DiningEvent> getUpcomingEvents(Long communityId, int page, int size) {
        return eventRepository.findByCommunityIdAndStatusInOrderByEventDateAsc(
                communityId, List.of("UPCOMING", "ONGOING"), PageRequest.of(page, size));
    }

    public Page<DiningEvent> getAllEvents(Long communityId, int page, int size) {
        return eventRepository.findByCommunityIdOrderByEventDateDesc(communityId, PageRequest.of(page, size));
    }

    public DiningEvent getEventById(Long id) {
        if (id == null) {
            throw new IllegalArgumentException("eventId is required");
        }
        return eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Dining event not found with id: " + id));
    }

    @Transactional
    public DiningEvent createEvent(DiningEvent event) {
        event.setId(null);
        event.setSpotsTaken(0);
        return eventRepository.save(event);
    }

    @Transactional
    public DiningEvent updateEventStatus(Long id, String status) {
        DiningEvent event = getEventById(id);
        event.setStatus(status);
        return eventRepository.save(event);
    }

    public List<DiningReservation> getUserReservations(Long userId) {
        return reservationRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    @Transactional
    public DiningReservation rsvp(Long userId, Long eventId, DiningReservation reservation) {
        if (reservationRepository.existsByEventIdAndUserIdAndStatusNot(eventId, userId, "CANCELLED")) {
            throw new IllegalStateException("Already reserved for this event");
        }
        DiningEvent event = getEventById(eventId);
        if (!List.of("UPCOMING", "ONGOING").contains(event.getStatus())) {
            throw new IllegalStateException("This event is not taking reservations");
        }
        int guests = reservation.getGuestCount() != null ? reservation.getGuestCount() : 1;
        if (guests < 1) {
            throw new IllegalArgumentException("guestCount must be at least 1");
        }
        if (guests > event.getMaxSpots() - event.getSpotsTaken()) {
            throw new IllegalStateException("Event does not have enough spots left");
        }
        reservation.setId(null);
        reservation.setStatus("CONFIRMED");
        reservation.setGuestCount(guests);
        reservation.setUserId(userId);
        reservation.setEventId(eventId);
        event.setSpotsTaken(event.getSpotsTaken() + guests);
        eventRepository.save(event);
        return reservationRepository.save(reservation);
    }

    @Transactional
    public DiningReservation cancelReservation(UserPrincipal principal, Long id) {
        DiningReservation reservation = reservationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Reservation not found with id: " + id));
        DiningEvent event = getEventById(reservation.getEventId());
        if (!TenantAccessGuard.userId(principal).equals(reservation.getUserId())) {
            TenantAccessGuard.assertManagerOf(principal, event.getCommunityId());
        }
        if ("CANCELLED".equals(reservation.getStatus())) {
            return reservation;
        }
        reservation.setStatus("CANCELLED");
        event.setSpotsTaken(Math.max(0, event.getSpotsTaken() - reservation.getGuestCount()));
        eventRepository.save(event);
        return reservationRepository.save(reservation);
    }
}
