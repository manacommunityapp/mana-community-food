package com.manacommunity.api.security;

import com.jayway.jsonpath.JsonPath;
import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.model.CommerceWallet;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.commerce.core.repository.CommerceWalletRepository;
import com.manacommunity.api.food.freshkitchen.model.FoodProductionBatch;
import com.manacommunity.api.food.freshkitchen.repository.FoodProductionBatchRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentItem;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentItemRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** A buyer who has left their community has no wallet to credit, which is how a refund fails here. */
class FreshRefundTest extends ApiTestSupport {

    @Autowired VmsVendorRepository vendors;
    @Autowired VendorProductRepository products;
    @Autowired CommerceOrderRepository orders;
    @Autowired CommerceOrderItemRepository orderItems;
    @Autowired FreshFulfilmentGroupRepository groups;
    @Autowired FreshFulfilmentItemRepository items;
    @Autowired FoodProductionBatchRepository batches;
    @Autowired CommerceWalletRepository wallets;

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
        batch = batches.save(FoodProductionBatch.builder().batchNumber("R" + SEQ.incrementAndGet()).productId("p")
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
                .andExpect(jsonPath("$.affectedOrders[?(@.customerId==" + second.getId() + ")].customerNotified").value(false));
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

    private String recall() throws Exception {
        String created = post("/api/v1/fresh/recalls/initiate", platformAdmin, "{\"vendorProductId\":" + product.getId()
                + ",\"batchId\":" + batch.getId() + ",\"severity\":\"MAJOR\",\"reason\":\"glass\",\"initiatedByUserId\":1}", 200)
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
