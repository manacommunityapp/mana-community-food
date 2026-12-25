package com.manacommunity.api.fresh.dispatch.repository;

import com.manacommunity.api.fresh.dispatch.model.FreshDeliveryRoute;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface FreshDeliveryRouteRepository extends JpaRepository<FreshDeliveryRoute, Long> {
    Optional<FreshDeliveryRoute> findByRouteRef(String routeRef);
    List<FreshDeliveryRoute> findByManifestDateOrderByIdAsc(LocalDate manifestDate);
}
