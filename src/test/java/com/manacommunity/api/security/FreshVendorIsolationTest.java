package com.manacommunity.api.security;

import com.manacommunity.api.commerce.core.model.CommerceChannel;
import com.manacommunity.api.commerce.core.model.CommerceOrder;
import com.manacommunity.api.commerce.core.model.CommerceOrderItem;
import com.manacommunity.api.commerce.core.repository.CommerceOrderItemRepository;
import com.manacommunity.api.commerce.core.repository.CommerceOrderRepository;
import com.manacommunity.api.food.freshkitchen.model.BatchStatus;
import com.manacommunity.api.food.freshkitchen.model.FoodCategory;
import com.manacommunity.api.food.freshkitchen.model.FreshFoodProductConfig;
import com.manacommunity.api.food.freshkitchen.repository.FoodProductionBatchRepository;
import com.manacommunity.api.food.freshkitchen.repository.FreshFoodProductConfigRepository;
import com.manacommunity.api.fresh.catalog.model.FreshProductPricing;
import com.manacommunity.api.fresh.catalog.repository.FreshProductPricingRepository;
import com.manacommunity.api.fresh.fulfilment.model.FreshFulfilmentGroup;
import com.manacommunity.api.fresh.fulfilment.model.FulfilmentGroupStatus;
import com.manacommunity.api.fresh.fulfilment.repository.FreshFulfilmentGroupRepository;
import com.manacommunity.api.fresh.vendor.model.FreshVendorStaff;
import com.manacommunity.api.fresh.vendor.model.VendorStaffRole;
import com.manacommunity.api.fresh.vendor.repository.FreshVendorStaffRepository;
import com.manacommunity.api.vendor.commerce.model.VendorProduct;
import com.manacommunity.api.vendor.commerce.repository.VendorProductRepository;
import com.manacommunity.api.vendor.entity.VmsVendor;
import com.manacommunity.api.vendor.repository.VmsVendorRepository;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** Two vendors in two communities, and one order that buys from both. */
class FreshVendorIsolationTest extends ApiTestSupport {

    @Autowired VmsVendorRepository vendors;
    @Autowired VendorProductRepository products;
    @Autowired FreshVendorStaffRepository staff;
    @Autowired CommerceOrderRepository orders;
    @Autowired CommerceOrderItemRepository orderItems;
    @Autowired FreshFulfilmentGroupRepository groups;
    @Autowired FreshProductPricingRepository pricing;
    @Autowired FreshFoodProductConfigRepository productConfigs;
    @Autowired FoodProductionBatchRepository kitchenBatches;

    private Community home;
    private AppUser owner;
    private AppUser manager;
    private AppUser rivalOwner;
    private AppUser admin;
    private AppUser rivalAdmin;
    private AppUser platformAdmin;
    private AppUser buyer;
    private VmsVendor vendor;
    private VmsVendor rival;
    private VendorProduct product;
    private VendorProduct rivalProduct;

    @BeforeEach
    void seed() {
        home = community();
        Community away = community();
        owner = user("VENDOR", home);
        manager = user("VENDOR", home);
        rivalOwner = user("VENDOR", away);
        admin = user("ADMIN", home);
        rivalAdmin = user("ADMIN", away);
        platformAdmin = user("SUPER_ADMIN", away);
        buyer = user("MEMBER", home);
        vendor = vendor(home, owner);
        rival = vendor(away, rivalOwner);
        employ(vendor, owner, VendorStaffRole.VENDOR_OWNER);
        employ(vendor, manager, VendorStaffRole.VENDOR_MANAGER);
        employ(rival, rivalOwner, VendorStaffRole.VENDOR_OWNER);
        product = product(vendor, home, owner);
        rivalProduct = product(rival, away, rivalOwner);
    }

    @Test
    void vendorRecordsNeedStaffOfThatVendorOrItsCommunityAdmin() throws Exception {
        String base = "/api/v1/fresh";
        for (String path : new String[]{
                base + "/vendor/staff?vendorId=" + vendor.getId(),
                base + "/vendor/documents?vendorId=" + vendor.getId(),
                base + "/vendor/capabilities?vendorId=" + vendor.getId(),
                base + "/vendor/dashboard/summary?vendorId=" + vendor.getId(),
                base + "/processing/batches?vendorId=" + vendor.getId(),
                base + "/processing/recipes?vendorId=" + vendor.getId(),
                base + "/dispatch/purchase-orders?vendorId=" + vendor.getId(),
                base + "/dispatch/settlements?vendorId=" + vendor.getId(),
                base + "/fulfilment/vendors/" + vendor.getId() + "/groups",
                base + "/catalog/products/" + product.getId(),
                base + "/catalog/products/" + product.getId() + "/attributes",
                base + "/inventory/movements/product/" + product.getId(),
                base + "/inventory/wastage/product/" + product.getId(),
                "/api/v1/vendor/production-manifest?vendorId=" + vendor.getId(),
                "/api/v1/vendor/production-manifest/export?vendorId=" + vendor.getId(),
                "/api/v1/vendor/production-capacity?vendorId=" + vendor.getId()}) {
            get(path, owner, 200);
            get(path, admin, 200);
            get(path, platformAdmin, 200);
            get(path, rivalOwner, 403);
            get(path, rivalAdmin, 403);
            get(path, buyer, 403);
        }
    }

    @Test
    void platformWideActionsAreForThePlatformAdmin() throws Exception {
        get("/api/v1/fresh/recalls", admin, 403);
        get("/api/v1/fresh/recalls", platformAdmin, 200);
        get("/api/v1/fresh/dispatch/settlements", admin, 403);
        get("/api/v1/fresh/dispatch/settlements", platformAdmin, 200);
        post("/api/v1/fresh/dispatch/settlements", admin, "{\"vendorId\":" + vendor.getId() + "}", 403);
        post("/api/v1/fresh/dispatch/settlements/1/approve", admin, null, 403);
        post("/api/v1/fresh/admin/pilot/seed", admin, null, 403);
        post("/api/v1/fresh/admin/pilot/seed", platformAdmin, null, 409);
        get("/api/v1/vendor/production-manifest?vendorId=VND-FRESH-KITCHEN", owner, 403);
        get("/api/v1/vendor/production-manifest?vendorId=VND-FRESH-KITCHEN", platformAdmin, 200);
    }

    @Test
    void capabilitiesAreReviewedByTheVendorsOwnCommunity() throws Exception {
        String apply = "{\"vendorId\":" + vendor.getId() + ",\"capabilityType\":\"%s\"}"
                .formatted(com.manacommunity.api.fresh.vendor.model.FreshVendorCapabilityType.values()[0]);
        post("/api/v1/fresh/vendor/capabilities/apply", rivalOwner, apply, 403);
        String created = post("/api/v1/fresh/vendor/capabilities/apply", owner, apply, 201).andReturn().getResponse().getContentAsString();
        String review = "/api/v1/fresh/admin/capabilities/" + com.jayway.jsonpath.JsonPath.read(created, "$.id") + "/review";
        get("/api/v1/fresh/admin/capabilities/pending", owner, 403);
        get("/api/v1/fresh/admin/capabilities/pending", admin, 200).andExpect(jsonPath("$.length()").value(1));
        get("/api/v1/fresh/admin/capabilities/pending", rivalAdmin, 200).andExpect(jsonPath("$.length()").value(0));
        post(review, owner, "{\"approved\":true}", 403);
        post(review, rivalAdmin, "{\"approved\":true}", 403);
        post(review, admin, "{\"approved\":true}", 200);
    }

    @Test
    void onlyAnOwnerAppointsOwnersAndOnlyFromTheCommunity() throws Exception {
        String body = "{\"vendorId\":" + vendor.getId() + ",\"userId\":%d,\"vendorRole\":\"%s\"}";
        String path = "/api/v1/fresh/vendor/staff";
        post(path, manager, body.formatted(manager.getId(), "VENDOR_OWNER"), 403);
        post(path, manager, body.formatted(owner.getId(), "PACKING_STAFF"), 403);
        post(path, manager, body.formatted(buyer.getId(), "PACKING_STAFF"), 201);
        post(path, manager, body.formatted(rivalOwner.getId(), "PACKING_STAFF"), 403);
        post(path, rivalOwner, body.formatted(rivalOwner.getId(), "VENDOR_OWNER"), 403);
        post(path, owner, body.formatted(manager.getId(), "VENDOR_OWNER"), 201);
    }

    @Test
    void pricesTakeEffectOnlyOnceApprovedAndCommissionIsNotTheVendors() throws Exception {
        Long current = pricing.save(FreshProductPricing.builder().vendorProduct(product).effectiveFrom(java.time.LocalDate.now())
                .vendorCostPrice(new BigDecimal("100")).manaCommissionPct(new BigDecimal("12")).residentSellingPrice(new BigDecimal("118"))
                .isActive(true).adminApproved(true).build()).getId();
        String proposal = "{\"vendorProductId\":" + product.getId() + ",\"vendorCostPrice\":200,\"manaCommissionPct\":0}";
        String simulate = "/api/v1/fresh/catalog/products/pricing/simulate";
        String active = "/api/v1/fresh/catalog/products/" + product.getId() + "/pricing/active";
        post(simulate, rivalOwner, proposal, 403);
        String created = post(simulate, owner, proposal, 200)
                .andExpect(jsonPath("$.manaCommissionPct").value(12)).andReturn().getResponse().getContentAsString();
        get(active, owner, 200).andExpect(jsonPath("$.id").value(current));

        String approve = "/api/v1/fresh/catalog/admin/pricing/" + com.jayway.jsonpath.JsonPath.read(created, "$.id") + "/approve";
        post(approve, owner, null, 403);
        post(approve, rivalAdmin, null, 403);
        post(approve, admin, null, 200);
        get(active, owner, 200).andExpect(jsonPath("$.vendorCostPrice").value(200));
    }

    @Test
    void eachVendorHandlesOnlyItsPartOfAnOrder() throws Exception {
        CommerceOrder order = orderFromBoth();
        String groupsOf = "/api/v1/fresh/fulfilment/orders/" + order.getId() + "/groups";
        String split = "/api/v1/fresh/fulfilment/orders/" + order.getId() + "/split";
        AppUser stranger = user("VENDOR", home);
        post(split, stranger, null, 403);
        post(split, buyer, null, 403);
        post(split, owner, null, 200).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].handoverOtp").isEmpty()).andExpect(jsonPath("$[0].qrCodeToken").isEmpty());
        get(groupsOf, stranger, 403);
        get(groupsOf, buyer, 200).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].handoverOtp").isNotEmpty());
        get(groupsOf, rivalOwner, 200).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].vendorId").value(rival.getId()));

        FreshFulfilmentGroup group = groups.findByVendorId(vendor.getId()).get(0);
        String path = "/api/v1/fresh/fulfilment/groups/" + group.getId();
        get(path, rivalOwner, 403);
        get(path, owner, 200).andExpect(jsonPath("$.handoverOtp").isEmpty());
        post(path + "/status", rivalOwner, "{\"status\":\"DISPATCHED\"}", 403);
        post(path + "/status", owner, "{\"status\":\"DISPATCHED\"}", 200);
        post(path + "/status", owner, "{\"status\":\"DELIVERED\"}", 403);
        post(path + "/verify-handover", rivalOwner, "{\"otp\":\"" + group.getHandoverOtp() + "\"}", 403);
        post(path + "/verify-handover", owner, "{\"otp\":\"" + group.getHandoverOtp() + "\"}", 200)
                .andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    @Test
    void wrongHandoverCodesLockTheGroup() throws Exception {
        CommerceOrder order = orderFromBoth();
        post("/api/v1/fresh/fulfilment/orders/" + order.getId() + "/split", owner, null, 200);
        FreshFulfilmentGroup group = groups.findByVendorId(vendor.getId()).get(0);
        String verify = "/api/v1/fresh/fulfilment/groups/" + group.getId() + "/verify-handover";
        for (int i = 0; i < 4; i++) {
            post(verify, owner, "{\"otp\":\"x\"}", 400);
        }
        post(verify, owner, "{\"otp\":\"x\"}", 429);
        post(verify, owner, "{\"otp\":\"" + group.getHandoverOtp() + "\"}", 429);
        assertThat(groups.findById(group.getId()).orElseThrow().getStatus()).isEqualTo(FulfilmentGroupStatus.CREATED);
    }

    @Test
    void weighingChargesTheBuyerOnceAndOnlyByTheVendorPackingTheItem() throws Exception {
        CommerceOrder order = orderFromBoth();
        String groupsJson = post("/api/v1/fresh/fulfilment/orders/" + order.getId() + "/split", owner, null, 200)
                .andReturn().getResponse().getContentAsString();
        Object itemId = com.jayway.jsonpath.JsonPath.read(groupsJson, "$[0].items[0].id");
        String body = "{\"fulfilmentItemId\":" + itemId + ",\"actualWeightG\":1.1}";
        post("/api/v1/fresh/weight/adjust", rivalOwner, body, 403);
        post("/api/v1/fresh/weight/adjust", owner, body, 200);
        post("/api/v1/fresh/weight/adjust", owner, body, 409);
        get("/api/v1/fresh/weight/order/" + order.getId(), buyer, 200).andExpect(jsonPath("$.length()").value(1));
        get("/api/v1/fresh/weight/order/" + order.getId(), rivalOwner, 200).andExpect(jsonPath("$.length()").value(0));
        get("/api/v1/fresh/weight/item/" + itemId, rivalOwner, 403);
    }

    @Test
    void stockRecordsAreKeptPerVendor() throws Exception {
        String wastage = "{\"vendorProductId\":" + product.getId() + ",\"quantity\":1,\"costPricePerUnit\":10,\"wastageCategory\":\"%s\",\"recordedByUserId\":1}"
                .formatted(com.manacommunity.api.fresh.inventory.model.WastageCategory.values()[0]);
        post("/api/v1/fresh/inventory/wastage", rivalOwner, wastage, 403);
        post("/api/v1/fresh/inventory/wastage", owner, wastage, 200).andExpect(jsonPath("$.recordedByUserId").value(owner.getId()));
        get("/api/v1/fresh/inventory/wastage", owner, 200).andExpect(jsonPath("$.length()").value(1));
        get("/api/v1/fresh/inventory/wastage", rivalOwner, 200).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void aVendorCannotOrderOrProduceWithAnotherVendorsProduct() throws Exception {
        String po = "{\"vendorId\":" + vendor.getId() + ",\"targetDeliveryDate\":\"2030-01-01\",\"items\":[{\"vendorProductId\":%d,\"quantity\":1,\"unitCost\":5}]}";
        post("/api/v1/fresh/dispatch/purchase-orders", owner, po.formatted(rivalProduct.getId()), 400);
        String created = post("/api/v1/fresh/dispatch/purchase-orders", owner, po.formatted(product.getId()), 200)
                .andReturn().getResponse().getContentAsString();
        String status = "/api/v1/fresh/dispatch/purchase-orders/" + com.jayway.jsonpath.JsonPath.read(created, "$.id") + "/status?status=SENT_TO_VENDOR";
        call(HttpMethod.PUT, status, rivalOwner, null, 403);
        call(HttpMethod.PUT, status, owner, null, 200);

        String batch = "{\"vendorId\":" + vendor.getId() + ",\"vendorProductId\":%d,\"productionDate\":\"2030-01-01\",\"rawMaterialInputQty\":10}";
        post("/api/v1/fresh/processing/batches", owner, batch.formatted(rivalProduct.getId()), 400);
        String made = post("/api/v1/fresh/processing/batches", owner, batch.formatted(product.getId()), 200)
                .andReturn().getResponse().getContentAsString();
        String path = "/api/v1/fresh/processing/batches/" + com.jayway.jsonpath.JsonPath.read(made, "$.id");
        get(path, owner, 200);
        get(path, rivalOwner, 403);
        call(HttpMethod.PUT, path + "/output", rivalOwner, "{\"actualOutputQty\":1}", 403);
        post(path + "/release", rivalOwner, "{\"releaseDecision\":\"APPROVED\"}", 403);
    }

    @Test
    void deliveryRunsShowEachPersonOnlyTheirStops() throws Exception {
        CommerceOrder order = orderFromBoth();
        AppUser runner = user("MEMBER", home);
        String body = "{\"communityId\":" + home.getId() + ",\"deliveryDate\":\"2030-01-01\",\"assignedRunnerId\":" + runner.getId()
                + ",\"items\":[{\"commerceOrderId\":" + order.getId() + ",\"customerName\":\"A\"},{\"customerName\":\"B\"}]}";
        post("/api/v1/fresh/dispatch/delivery-batches", rivalAdmin, body, 403);
        String created = post("/api/v1/fresh/dispatch/delivery-batches", admin, body, 200).andReturn().getResponse().getContentAsString();
        String list = "/api/v1/fresh/dispatch/delivery-batches?date=2030-01-01&communityId=" + home.getId();
        get(list, admin, 200).andExpect(jsonPath("$[0].items.length()").value(2));
        get(list, runner, 200).andExpect(jsonPath("$[0].items.length()").value(2));
        get(list, owner, 200).andExpect(jsonPath("$[0].items.length()").value(1));
        get(list, buyer, 200).andExpect(jsonPath("$.length()").value(0));

        Object batchId = com.jayway.jsonpath.JsonPath.read(created, "$.id");
        List<Integer> second = com.jayway.jsonpath.JsonPath.read(created, "$.items[?(@.customerName=='B')].id");
        String handover = "/api/v1/fresh/dispatch/delivery-items/" + second.get(0) + "/handover";
        call(HttpMethod.PUT, handover, owner, "{\"handoverStatus\":\"DELIVERED\"}", 403);
        call(HttpMethod.PUT, handover, runner, "{\"handoverStatus\":\"DELIVERED\"}", 200);
        String status = "/api/v1/fresh/dispatch/delivery-batches/" + batchId + "/status?status=IN_TRANSIT";
        call(HttpMethod.PUT, status, rivalAdmin, null, 403);
        call(HttpMethod.PUT, status, admin, null, 200);
    }

    @Test
    void aBatchThatFailsItsTemperatureCheckStaysRejected() throws Exception {
        String config = "K" + SEQ.incrementAndGet();
        productConfigs.save(FreshFoodProductConfig.builder().productId(config).name("Batter")
                .category(FoodCategory.BATTER).unitPrice(BigDecimal.TEN).build());
        String number = "B" + SEQ.incrementAndGet();
        String body = "{\"batchNumber\":\"" + number + "\",\"productId\":\"" + config + "\",\"vendorId\":\"" + vendor.getId() + "\",\"batchQuantity\":5}";
        post("/api/v1/vendor/batches", rivalOwner, body, 403);
        post("/api/v1/vendor/batches", owner, body, 201);
        String release = "/api/v1/vendor/batches/" + number + "/release";
        post(release, rivalOwner, "{\"storageTempCelsius\":3}", 403);
        post(release, owner, "{\"storageTempCelsius\":30}", 400);
        assertThat(kitchenBatches.findByBatchNumber(number).orElseThrow().getBatchStatus()).isEqualTo(BatchStatus.REJECTED);
        post(release, owner, "{\"storageTempCelsius\":3}", 409);
    }

    private CommerceOrder orderFromBoth() {
        CommerceOrder order = orders.save(CommerceOrder.builder().orderNumber("O" + SEQ.incrementAndGet())
                .channel(CommerceChannel.FOOD_DELIVERY).buyer(buyer).community(home)
                .subtotalAmount(new BigDecimal("200")).totalAmount(new BigDecimal("200")).build());
        for (VendorProduct p : List.of(product, rivalProduct)) {
            orderItems.save(CommerceOrderItem.builder().order(order).productId(String.valueOf(p.getId())).title("Item")
                    .unitPrice(new BigDecimal("100")).quantity(1).totalPrice(new BigDecimal("100")).build());
        }
        return order;
    }

    private VmsVendor vendor(Community community, AppUser user) {
        return vendors.save(VmsVendor.builder().businessName("Vendor").slug("v" + SEQ.incrementAndGet())
                .community(community).user(user).build());
    }

    private void employ(VmsVendor at, AppUser user, VendorStaffRole role) {
        staff.save(FreshVendorStaff.builder().vendor(at).user(user).vendorRole(role).isActive(true).build());
    }

    private VendorProduct product(VmsVendor of, Community community, AppUser user) {
        return products.save(VendorProduct.builder().vendor(of).community(community).vendorUser(user)
                .name("Tomato").category("VEG").build());
    }
}
