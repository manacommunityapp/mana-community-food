package com.manacommunity.api.security;

import com.jayway.jsonpath.JsonPath;
import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceWallet;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import com.manacommunity.api.food.freshkitchen.model.BatchStatus;
import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrder;
import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrderItem;
import com.manacommunity.api.food.freshkitchen.model.FoodProductionBatch;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketOrderRepository;
import com.manacommunity.api.food.freshkitchen.repository.FoodProductionBatchRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.common.event.DomainEventMessage;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.outbox.DomainEventOutboxRelay;
import com.manacommunity.common.outbox.DomainEventOutboxRepository;
import com.manacommunity.common.outbox.OutboxStatus;
import com.manacommunity.common.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** Recalls, their alerts, and refunds. A buyer who has left their community has no wallet, which is how a refund fails here. */
class FreshRecallTest extends ApiTestSupport {

    @Autowired VmsVendorRepository vendors;
    @Autowired VendorProductRepository products;
    @Autowired CommerceOrderRepository orders;
    @Autowired CommerceOrderItemRepository orderItems;
    @Autowired FreshFulfilmentGroupRepository groups;
    @Autowired FreshFulfilmentItemRepository items;
    @Autowired FoodProductionBatchRepository batches;
    @Autowired CommerceWalletRepository wallets;
    @Autowired DailyBasketOrderRepository baskets;
    @Autowired DomainEventOutboxRepository outbox;
    @Autowired DomainEventOutboxRelay relay;

    private Community home;
    private AppUser admin;
    private AppUser platformAdmin;
    private AppUser first;
    private AppUser second;
    private VmsVendor vendor;
    private VendorProduct product;
    private FoodProductionBatch batch;

    @BeforeEach
    void seed() {
        home = community();
        admin = user("ADMIN", home);
        platformAdmin = user("SUPER_ADMIN", community());
        first = user("MEMBER", home);
        second = user("MEMBER", home);
        vendor = vendors.save(VmsVendor.builder().businessName("Vendor").slug("r" + SEQ.incrementAndGet())
                .community(home).user(admin).build());
        product = products.save(VendorProduct.builder().vendor(vendor).community(home).vendorUser(admin)
                .name("Tomato").category("VEG").build());
        batch = batches.save(FoodProductionBatch.builder().batchNumber("R" + SEQ.incrementAndGet()).productId("p" + SEQ.incrementAndGet())
                .productName("Tomato").vendorId(String.valueOf(vendor.getId())).productionDate(LocalDate.now())
                .batchQuantity(5).expiryDateTime(LocalDateTime.now().plusDays(1)).build());
    }

    @Test
    void aFailedRecallRefundStaysOwedAndDoesNotHoldUpTheOthers() throws Exception {
        bought(second);
        bought(first);
        String refunds = recall();
        moveTo(second, null);

        post(refunds, platformAdmin, null, 200)
                .andExpect(jsonPath("$.status").value("INITIATED"))
                .andExpect(jsonPath("$.refundsPending").value(1))
                .andExpect(jsonPath("$.affectedOrders[?(@.customerId==" + second.getId() + ")].refundProcessed").value(false))
                .andExpect(jsonPath("$.alertsSent").value(0));
        assertThat(balance(first)).isEqualByComparingTo("100");

        moveTo(second, home);
        post(refunds, platformAdmin, null, 200)
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.refundsPending").value(0));
        post(refunds, platformAdmin, null, 200).andExpect(jsonPath("$.status").value("COMPLETED"));
        assertThat(balance(first)).as("retrying must not pay twice").isEqualByComparingTo("100");
        assertThat(balance(second)).isEqualByComparingTo("100");
        post("/api/v1/fresh/recalls/999999999/process-refunds", platformAdmin, null, 404);
    }

    @Test
    void twoRequestsAtOncePayEachBuyerOnce() throws Exception {
        bought(first);
        bought(second);
        String refunds = recall();
        atOnce(() -> post(refunds, platformAdmin, null, 200));
        assertThat(balance(first)).isEqualByComparingTo("100");
        assertThat(balance(second)).isEqualByComparingTo("100");
    }

    @Test
    void aFailedWeightRefundKeepsTheWeightAndCanBeRetriedOnce() throws Exception {
        FreshFulfilmentItem item = bought(first);
        moveTo(first, null);
        String recorded = post("/api/v1/fresh/weight/adjust", admin,
                "{\"fulfilmentItemId\":" + item.getId() + ",\"actualWeightG\":900}", 200)
                .andExpect(jsonPath("$.isRefundPending").value(true))
                .andExpect(jsonPath("$.walletTransactionRef").isEmpty())
                .andExpect(jsonPath("$.refundOrChargeAmount").value(10))
                .andReturn().getResponse().getContentAsString();
        assertThat(items.findById(item.getId()).orElseThrow().getBilledPrice()).isEqualByComparingTo("90");

        String pending = "/api/v1/fresh/weight/refunds/pending";
        AppUser rivalAdmin = user("ADMIN", community());
        get(pending, admin, 200).andExpect(jsonPath("$.length()").value(1));
        get(pending, rivalAdmin, 200).andExpect(jsonPath("$.length()").value(0));

        moveTo(first, home);
        String retry = "/api/v1/fresh/weight/adjustments/" + JsonPath.read(recorded, "$.id") + "/retry-refund";
        post(retry, rivalAdmin, null, 403);
        post(retry, first, null, 403);
        atOnce(() -> post(retry, admin, null, 200).andExpect(jsonPath("$.isRefundPending").value(false)));
        post(retry, admin, null, 200);
        assertThat(balance(first)).isEqualByComparingTo("10");
        get(pending, admin, 200).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aWeightRefundThatWorksIsPaidStraightAway() throws Exception {
        FreshFulfilmentItem item = bought(first);
        post("/api/v1/fresh/weight/adjust", admin, "{\"fulfilmentItemId\":" + item.getId() + ",\"actualWeightG\":900}", 200)
                .andExpect(jsonPath("$.isRefundPending").value(false))
                .andExpect(jsonPath("$.walletTransactionRef").isNotEmpty());
        assertThat(balance(first)).isEqualByComparingTo("10");
    }

    @Test
    void everyBuyerOfTheBatchIsAlertedOnceAndItSaysSoOnlyWhenSent() throws Exception {
        bought(first);
        bought(first);
        bought(second);
        String created = initiate("MAJOR", batch.getId(), 200)
                .andExpect(jsonPath("$.alertsQueued").value(2)).andExpect(jsonPath("$.alertsSent").value(0))
                .andExpect(jsonPath("$.affectedOrders[0].customerNotified").value(false))
                .andReturn().getResponse().getContentAsString();
        String path = "/api/v1/fresh/recalls/" + JsonPath.read(created, "$.id");

        relay.dispatchPendingEvents();
        get(path, platformAdmin, 200).andExpect(jsonPath("$.alertsSent").value(0));

        Mockito.when(notificationClient.publishDomainEvent(Mockito.any())).thenReturn(true);
        List<DomainEventMessage> sent = deliver();
        get(path, platformAdmin, 200).andExpect(jsonPath("$.alertsSent").value(2))
                .andExpect(jsonPath("$.affectedOrders[0].customerNotified").value(true))
                .andExpect(jsonPath("$.affectedOrders[0].notificationSentAt").isNotEmpty());

        DomainEventMessage toFirst = to(first, sent);
        assertThat(toFirst.getPriority()).isEqualTo("URGENT");
        assertThat(toFirst.getCommunityId()).isEqualTo(home.getId());
        assertThat(toFirst.getMetadata()).containsEntry("phone", first.getPhone());
        assertThat(toFirst.getMessage()).contains("Tomato", batch.getBatchNumber(), "glass", "Rs 200.00 will be refunded");
        assertThat(deliver()).as("nothing left to send").isEmpty();
    }

    @Test
    void buyersWhoOnlyMayHaveTheBatchAreWarnedWithoutARefund() throws Exception {
        batch.setExpiryDateTime(LocalDateTime.now().plusDays(3));
        batches.save(batch);
        FreshFulfilmentItem unrecorded = bought(first);
        unrecorded.setBatch(null);
        items.save(unrecorded);
        FreshFulfilmentItem otherBatch = bought(second);
        otherBatch.setBatch(anotherBatch());
        items.save(otherBatch);
        AppUser earlier = user("MEMBER", home);
        FreshFulfilmentItem before = bought(earlier);
        before.setBatch(null);
        items.save(before);
        FreshFulfilmentGroup delivered = before.getFulfilmentGroup();
        delivered.setDeliveredAt(Instant.now().minus(5, ChronoUnit.DAYS));
        groups.save(delivered);
        AppUser basketBuyer = user("MEMBER", home);
        DailyBasketOrder basket = DailyBasketOrder.builder().orderNumber("B" + SEQ.incrementAndGet()).buyerId(basketBuyer.getId())
                .communityId(home.getId()).estimatedDeliveryDate(LocalDate.now()).build();
        basket.getItems().add(DailyBasketOrderItem.builder().order(basket).productId(batch.getProductId()).title("Tomato")
                .unitPrice(BigDecimal.TEN).quantity(1).totalPrice(BigDecimal.TEN).build());
        baskets.save(basket);

        initiate("CRITICAL", batch.getId(), 200).andExpect(jsonPath("$.affectedOrdersCount").value(0))
                .andExpect(jsonPath("$.totalRefundAmount").value(0)).andExpect(jsonPath("$.alertsQueued").value(2));
        Mockito.when(notificationClient.publishDomainEvent(Mockito.any())).thenReturn(true);
        List<DomainEventMessage> sent = deliver();
        assertThat(sent).extracting(DomainEventMessage::getTargetUserId)
                .containsExactlyInAnyOrder(first.getId(), basketBuyer.getId());
        assertThat(to(first, sent).getMessage()).startsWith("You may have received").doesNotContain("refund");
    }

    @Test
    void aRecallWithoutABatchWarnsEveryRecentBuyer() throws Exception {
        bought(first);
        FreshFulfilmentItem cancelled = bought(second);
        cancelled.getFulfilmentGroup().setStatus(FulfilmentGroupStatus.CANCELLED);
        groups.save(cancelled.getFulfilmentGroup());
        initiate("MINOR", null, 200).andExpect(jsonPath("$.alertsQueued").value(1));
        Mockito.when(notificationClient.publishDomainEvent(Mockito.any())).thenReturn(true);
        DomainEventMessage message = to(first, deliver());
        assertThat(message.getPriority()).isEqualTo("HIGH");
        assertThat(message.getMetadata()).as("no SMS for a minor recall").isNull();
    }

    @Test
    void aBatchIsRecalledOnlyOnce() throws Exception {
        bought(first);
        AtomicInteger accepted = new AtomicInteger();
        atOnce(() -> {
            int status = mvc.perform(MockMvcRequestBuilders.post("/api/v1/fresh/recalls/initiate")
                    .header("Authorization", "Bearer " + tokens.generateToken(platformAdmin))
                    .contentType(MediaType.APPLICATION_JSON).content(recallBody("MAJOR", batch.getId())))
                    .andReturn().getResponse().getStatus();
            assertThat(status).isIn(200, 409);
            return status == 200 ? accepted.incrementAndGet() : 0;
        });
        assertThat(accepted.get()).isEqualTo(1);
        initiate("MAJOR", batch.getId(), 409);
        initiate("MAJOR", 999999999L, 404);
    }

    @Test
    void aRecallTakesTheNumberPrintedOnThePack() throws Exception {
        bought(first);
        String path = "/api/v1/fresh/recalls/initiate";
        String body = "{\"vendorProductId\":" + product.getId() + ",\"batchId\":%s,\"batchNumber\":\"%s\","
                + "\"severity\":\"MAJOR\",\"reason\":\"glass\",\"initiatedByUserId\":1}";
        FoodProductionBatch foreign = anotherBatch();
        foreign.setVendorId("999999999");
        batches.save(foreign);

        post(path, platformAdmin, body.formatted("null", "TYPO-1"), 404)
                .andExpect(jsonPath("$.message").value("No batch with the number TYPO-1 was found"));
        post(path, platformAdmin, body.formatted("null", foreign.getBatchNumber()), 400);
        post(path, platformAdmin, body.formatted(anotherBatch().getId(), batch.getBatchNumber()), 400);
        assertThat(batches.findById(foreign.getId()).orElseThrow().getBatchStatus())
                .as("a refused recall must not quarantine the batch").isEqualTo(BatchStatus.RELEASED);

        post(path, platformAdmin, body.formatted("null", " " + batch.getBatchNumber() + " "), 200)
                .andExpect(jsonPath("$.batchNumber").value(batch.getBatchNumber()))
                .andExpect(jsonPath("$.affectedOrdersCount").value(1));
        post(path, platformAdmin, body.formatted("null", batch.getBatchNumber()), 409);
    }

    @Test
    void thePackerRecordsTheBatchSoTheRecallFindsTheBuyer() throws Exception {
        FreshFulfilmentItem item = bought(first);
        item.setBatch(null);
        items.save(item);
        String path = "/api/v1/fresh/fulfilment/items/" + item.getId() + "/batch";
        String body = "{\"batchNumber\":\"" + batch.getBatchNumber() + "\"}";
        post(path, first, body, 403);
        post(path, user("ADMIN", community()), body, 403);
        post(path, admin, body, 409);
        batch.setBatchStatus(BatchStatus.RELEASED);
        batches.save(batch);
        post(path, admin, "{\"batchNumber\":\"nope\"}", 404);
        FoodProductionBatch foreign = anotherBatch();
        foreign.setVendorId("999999999");
        batches.save(foreign);
        post(path, admin, "{\"batchNumber\":\"" + foreign.getBatchNumber() + "\"}", 400);
        post(path, admin, body, 200).andExpect(jsonPath("$.batchNumber").value(batch.getBatchNumber()));

        initiate("MAJOR", batch.getId(), 200).andExpect(jsonPath("$.affectedOrdersCount").value(1))
                .andExpect(jsonPath("$.totalRefundAmount").value(100));
        post(path, admin, body, 409);
    }

    private ResultActions initiate(String severity, Long batchId, int expected) throws Exception {
        return post("/api/v1/fresh/recalls/initiate", platformAdmin, recallBody(severity, batchId), expected);
    }

    private String recallBody(String severity, Long batchId) {
        return "{\"vendorProductId\":" + product.getId() + ",\"batchId\":" + batchId + ",\"severity\":\"" + severity
                + "\",\"reason\":\"glass\",\"initiatedByUserId\":1}";
    }

    /** Runs the relay for this recall's buyers as if every retry were due now, and returns what it sent. */
    private List<DomainEventMessage> deliver() {
        Mockito.clearInvocations(notificationClient);
        outbox.findAll().stream().filter(e -> e.getStatus() == OutboxStatus.PENDING).forEach(e -> {
            e.setNextAttemptAt(Instant.now().minusSeconds(1));
            outbox.save(e);
        });
        relay.dispatchPendingEvents();
        ArgumentCaptor<DomainEventMessage> sent = ArgumentCaptor.forClass(DomainEventMessage.class);
        Mockito.verify(notificationClient, Mockito.atLeast(0)).publishDomainEvent(sent.capture());
        return sent.getAllValues().stream().filter(m -> home.getId().equals(m.getCommunityId())).toList();
    }

    private DomainEventMessage to(AppUser user, List<DomainEventMessage> sent) {
        return sent.stream().filter(m -> user.getId().equals(m.getTargetUserId())).findFirst().orElseThrow();
    }

    private FoodProductionBatch anotherBatch() {
        return batches.save(FoodProductionBatch.builder().batchNumber("R" + SEQ.incrementAndGet()).productId("other")
                .productName("Tomato").vendorId(String.valueOf(vendor.getId())).productionDate(LocalDate.now())
                .batchStatus(BatchStatus.RELEASED).batchQuantity(5).expiryDateTime(LocalDateTime.now().plusDays(1)).build());
    }

    private String recall() throws Exception {
        String created = initiate("MAJOR", batch.getId(), 200)
                .andExpect(jsonPath("$.refundsPending").value(2)).andReturn().getResponse().getContentAsString();
        return "/api/v1/fresh/recalls/" + JsonPath.read(created, "$.id") + "/process-refunds";
    }

    /** One kilo for 100, from the batch that gets recalled. */
    private FreshFulfilmentItem bought(AppUser buyer) {
        BigDecimal hundred = new BigDecimal("100");
        CommerceOrder order = orders.save(CommerceOrder.builder().orderNumber("R" + SEQ.incrementAndGet())
                .channel(CommerceChannel.FOOD_DELIVERY).buyer(buyer).community(home).subtotalAmount(hundred).totalAmount(hundred).build());
        CommerceOrderItem line = orderItems.save(CommerceOrderItem.builder().order(order).productId(String.valueOf(product.getId()))
                .title("Tomato").unitPrice(hundred).quantity(1).totalPrice(hundred).build());
        FreshFulfilmentGroup group = groups.save(FreshFulfilmentGroup.builder().groupReference("G" + SEQ.incrementAndGet())
                .order(order).vendor(vendor)
                .fulfilmentOwnerType(com.manacommunity.api.fresh.catalog.model.FulfilmentOwnerType.values()[0])
                .deliveryMode(com.manacommunity.api.fresh.catalog.model.DeliveryMode.values()[0]).build());
        return items.save(FreshFulfilmentItem.builder().fulfilmentGroup(group).orderItem(line).vendorProduct(product).batch(batch)
                .requestedQuantity(BigDecimal.ONE).unitOfMeasure("KG").unitPrice(hundred).billedPrice(hundred).build());
    }

    private void moveTo(AppUser user, Community community) {
        AppUser current = users.findById(user.getId()).orElseThrow();
        current.setCommunity(community);
        users.save(current);
    }

    private BigDecimal balance(AppUser user) {
        return wallets.findByUserIdAndCommunityId(user.getId(), home.getId()).map(CommerceWallet::getBalance).orElse(BigDecimal.ZERO);
    }

    private void atOnce(Callable<?> request) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CyclicBarrier start = new CyclicBarrier(2);
            Callable<Object> together = () -> {
                start.await();
                return request.call();
            };
            for (Future<Object> done : List.of(pool.submit(together), pool.submit(together))) {
                done.get();
            }
        } finally {
            pool.shutdown();
        }
    }
}
