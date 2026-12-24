package com.manacommunity.api.security;

import com.manacommunity.api.food.freshkitchen.model.DailyBasketOrder;
import com.manacommunity.api.food.freshkitchen.model.FoodCategory;
import com.manacommunity.api.food.freshkitchen.model.FreshFoodProductConfig;
import com.manacommunity.api.food.freshkitchen.repository.DailyBasketOrderRepository;
import com.manacommunity.api.food.freshkitchen.repository.FreshFoodProductConfigRepository;
import com.manacommunity.api.food.grouporder.entity.GroupOrder;
import com.manacommunity.api.food.grouporder.repository.GroupOrderRepository;
import com.manacommunity.api.food.model.*;
import com.manacommunity.api.food.repository.*;
import com.manacommunity.common.model.Community;
import com.manacommunity.common.user.model.AppUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class FoodTenantIsolationTest extends ApiTestSupport {

    @Autowired FoodRestaurantRepository restaurants;
    @Autowired MenuItemRepository menuItems;
    @Autowired FoodOrderRepository orders;
    @Autowired DiningEventRepository events;
    @Autowired DiningReservationRepository reservations;
    @Autowired FoodChefProfileRepository chefs;
    @Autowired FoodRecipeRepository recipes;
    @Autowired GroceryItemRepository groceryItems;
    @Autowired PantryItemRepository pantry;
    @Autowired SubscriptionPlanRepository plans;
    @Autowired GroupOrderRepository groupOrders;
    @Autowired DailyBasketOrderRepository basketOrders;
    @Autowired FreshFoodProductConfigRepository productConfigs;

    private Community own;
    private Community other;
    private AppUser resident;
    private AppUser neighbour;
    private AppUser owner;
    private AppUser admin;
    private AppUser outsider;
    private AppUser foreignAdmin;
    private AppUser platformAdmin;

    @BeforeEach
    void seed() {
        own = community();
        other = community();
        resident = user("MEMBER", own);
        neighbour = user("MEMBER", own);
        owner = user("MEMBER", own);
        admin = user("ADMIN", own);
        outsider = user("MEMBER", other);
        foreignAdmin = user("ADMIN", other);
        platformAdmin = user("SUPER_ADMIN", other);
    }

    @Test
    void everyEndpointNeedsALogin() throws Exception {
        for (String path : new String[]{"/api/food/restaurants", "/api/food/cart", "/api/food/chefs", "/api/food/recipes",
                "/api/food/dining/events", "/api/food/grocery/items", "/api/food/pantry/items", "/api/food/kds/orders",
                "/api/food/subscriptions/plans", "/api/group-orders", "/api/v1/daily-basket", "/api/v1/fresh-kitchen/products",
                "/api/v1/vendor/production-capacity", "/api/v1/fresh/products", "/api/v1/fresh/recalls",
                "/api/v1/fresh/admin/capabilities/pending", "/api/v1/fresh/inventory/wastage", "/actuator/env"}) {
            get(path, null, 401);
        }
        get("/actuator/health", null, 200);
        get("/actuator/env", admin, 403);
    }

    @Test
    void restaurantsBelongToTheirOwnerAndCommunity() throws Exception {
        FoodRestaurant mine = restaurant(own, owner, "APPROVED");
        String path = "/api/food/restaurants/" + mine.getId();
        get(path, resident, 200);
        get(path, outsider, 403);
        get(path + "/menu", outsider, 403);
        get(path + "/categories", outsider, 403);
        get(path + "/combos", outsider, 403);

        String edit = "{\"name\":\"Renamed\",\"ownerId\":" + resident.getId() + "}";
        call(HttpMethod.PUT, path, resident, edit, 403);
        call(HttpMethod.PUT, path, foreignAdmin, edit, 403);
        call(HttpMethod.PUT, path, owner, edit, 200).andExpect(jsonPath("$.ownerId").value(owner.getId()));
        call(HttpMethod.PUT, path, admin, edit, 200);
        post(path + "/menu", resident, "{\"name\":\"Dosa\",\"price\":1}", 403);
        post(path + "/categories", resident, "{\"name\":\"Mains\"}", 403);
        post(path + "/categories", owner, "{\"name\":\"Mains\"}", 200);
        call(HttpMethod.PATCH, path + "/status", owner, "{\"status\":\"REJECTED\"}", 403);
        call(HttpMethod.PATCH, path + "/status", foreignAdmin, "{\"status\":\"REJECTED\"}", 403);
        call(HttpMethod.PATCH, path + "/status", admin, "{\"status\":\"APPROVED\"}", 200);
    }

    @Test
    void aNewRestaurantCannotOverwriteAnotherOrApproveItself() throws Exception {
        FoodRestaurant victim = restaurant(own, owner, "APPROVED");
        post("/api/food/restaurants", resident, "{\"id\":" + victim.getId() + ",\"name\":\"Mine\",\"status\":\"APPROVED\","
                + "\"rating\":5,\"communityId\":" + other.getId() + "}", 200)
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.communityId").value(own.getId()));
        assertThat(restaurants.findById(victim.getId()).orElseThrow().getOwnerId()).isEqualTo(owner.getId());

        Long pending = restaurants.findByOwnerId(resident.getId()).orElseThrow().getId();
        get("/api/food/restaurants/" + pending, neighbour, 404);
        get("/api/food/restaurants/" + pending, resident, 200);
        get("/api/food/restaurants/" + pending, admin, 200);
        get("/api/food/restaurants", neighbour, 200).andExpect(jsonPath("$.content.length()").value(1));
        get("/api/food/restaurants/featured", outsider, 200).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void theCartIsTheCallersAndUsesMenuPrices() throws Exception {
        FoodRestaurant mine = restaurant(own, owner, "APPROVED");
        FoodRestaurant foreign = restaurant(other, outsider, "APPROVED");
        Long dosa = menuItem(mine, "80");
        Long foreignItem = menuItem(foreign, "50");
        String body = "{\"restaurantId\":%d,\"menuItemId\":%d,\"itemName\":\"free\",\"price\":0.01,\"quantity\":%d}";

        get("/api/food/cart?communityId=" + own.getId() + "&userId=" + neighbour.getId(), resident, 403);
        get("/api/food/cart?communityId=" + other.getId() + "&userId=" + resident.getId(), resident, 403);
        get("/api/food/cart?communityId=" + own.getId() + "&userId=" + resident.getId(), resident, 200);
        post("/api/food/cart/items", resident, body.formatted(mine.getId(), dosa, 2), 200)
                .andExpect(jsonPath("$.items[0].price").value(80))
                .andExpect(jsonPath("$.items[0].itemName").value("Dish"))
                .andExpect(jsonPath("$.subtotal").value(160));
        post("/api/food/cart/items", resident, body.formatted(mine.getId(), dosa, -5), 400);
        post("/api/food/cart/items", neighbour, body.formatted(mine.getId(), foreignItem, 1), 404);
        post("/api/food/cart/items", neighbour, body.formatted(foreign.getId(), foreignItem, 1), 403);
    }

    @Test
    void kitchenAndDeliveryAreForTheRestaurantAndTheOtpForTheBuyer() throws Exception {
        FoodRestaurant mine = restaurant(own, owner, "APPROVED");
        Long id = orders.save(FoodOrder.builder().userId(resident.getId()).restaurantId(mine.getId())
                .communityId(own.getId()).totalAmount(BigDecimal.TEN).build()).getId();

        get("/api/food/kds/orders?restaurantId=" + mine.getId(), resident, 403);
        get("/api/food/kds/orders?restaurantId=" + mine.getId(), foreignAdmin, 403);
        for (String step : new String[]{"accept", "ready", "reject"}) {
            post("/api/food/kds/orders/" + id + "/" + step, neighbour, null, 403);
        }
        post("/api/food/kds/orders/" + id + "/accept", owner, null, 200);
        post("/api/food/kds/orders/" + id + "/ready", owner, null, 200).andExpect(jsonPath("$.deliveryOtp").isEmpty());
        get("/api/food/kds/orders?restaurantId=" + mine.getId(), owner, 200).andExpect(jsonPath("$[0].deliveryOtp").isEmpty());

        String delivery = "/api/food/delivery/" + id;
        post(delivery + "/dispatch", resident, null, 403);
        post(delivery + "/complete", owner, "{}", 409);
        post(delivery + "/dispatch", owner, null, 200).andExpect(jsonPath("$.deliveryOtp").isEmpty());
        get(delivery + "/status", neighbour, 403);
        get(delivery + "/status", owner, 200).andExpect(jsonPath("$.deliveryOtp").isEmpty());
        get(delivery + "/status", resident, 200).andExpect(jsonPath("$.deliveryOtp").isNotEmpty());

        String otp = orders.findById(id).orElseThrow().getDeliveryOtp();
        assertThat(otp).as("hiding the code from the kitchen must not erase it").hasSize(6);
        post(delivery + "/complete", owner, "{\"otp\":\"nope\"}", 400);
        post(delivery + "/complete", neighbour, "{\"otp\":\"" + otp + "\"}", 403);
        post(delivery + "/complete", owner, "{\"otp\":\"" + otp + "\"}", 200).andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    @Test
    void diningEventsAndReservations() throws Exception {
        DiningEvent mine = event(own, 5);
        DiningEvent foreign = event(other, 5);
        get("/api/food/dining/events/" + foreign.getId(), resident, 403);
        post("/api/food/dining/events", resident, "{\"title\":\"t\"}", 403);
        post("/api/food/dining/events", admin, "{\"title\":\"t\",\"eventDate\":\"2030-01-01T10:00:00\",\"communityId\":" + other.getId() + "}", 403);
        post("/api/food/dining/events", admin, "{\"id\":" + foreign.getId() + ",\"title\":\"Hijack\",\"eventType\":\"POTLUCK\",\"eventDate\":\"2030-01-01T10:00:00\"}", 200)
                .andExpect(jsonPath("$.communityId").value(own.getId()));
        assertThat(events.findById(foreign.getId()).orElseThrow().getTitle()).isEqualTo("Dinner");
        call(HttpMethod.PATCH, "/api/food/dining/events/" + foreign.getId() + "/status", admin, "{\"status\":\"CANCELLED\"}", 403);

        post("/api/food/dining/rsvp", resident, "{\"eventId\":" + foreign.getId() + "}", 403);
        post("/api/food/dining/rsvp", resident, "{\"eventId\":" + mine.getId() + ",\"guestCount\":-3}", 400);
        post("/api/food/dining/rsvp", resident, "{\"eventId\":" + mine.getId() + ",\"guestCount\":6}", 409);
        post("/api/food/dining/rsvp", resident, "{\"eventId\":" + mine.getId() + ",\"guestCount\":3}", 200);
        Long id = reservations.findByEventId(mine.getId()).get(0).getId();
        String cancel = "/api/food/dining/reservations/" + id + "/cancel";
        call(HttpMethod.PATCH, cancel, neighbour, null, 403);
        call(HttpMethod.PATCH, cancel, resident, null, 200);
        call(HttpMethod.PATCH, cancel, resident, null, 200);
        assertThat(events.findById(mine.getId()).orElseThrow().getSpotsTaken()).isZero();
    }

    @Test
    void chefsCannotVerifyThemselves() throws Exception {
        String body = "{\"userId\":" + neighbour.getId() + ",\"communityId\":" + other.getId()
                + ",\"chefName\":\"Asha\",\"fssaiLicenseNumber\":\"%s\",\"isVerified\":true,\"hygieneRating\":5}";
        post("/api/food/chefs", resident, body.formatted("A"), 200)
                .andExpect(jsonPath("$.userId").value(resident.getId()))
                .andExpect(jsonPath("$.communityId").value(own.getId()))
                .andExpect(jsonPath("$.isVerified").value(false));
        Long id = chefs.findByUserId(resident.getId()).orElseThrow().getId();
        post("/api/food/chefs/" + id + "/verify", resident, null, 403);
        post("/api/food/chefs/" + id + "/verify", foreignAdmin, null, 403);
        post("/api/food/chefs/" + id + "/verify", admin, null, 200);
        post("/api/food/chefs", resident, body.formatted("A"), 200).andExpect(jsonPath("$.isVerified").value(true));
        post("/api/food/chefs", resident, body.formatted("B"), 200).andExpect(jsonPath("$.isVerified").value(false));
        get("/api/food/chefs/" + resident.getId(), outsider, 403);
        get("/api/food/chefs?communityId=" + own.getId(), outsider, 403);
    }

    @Test
    void recipesStayInTheirCommunity() throws Exception {
        Long foreign = recipes.save(FoodRecipe.builder().title("Secret").authorId(outsider.getId()).communityId(other.getId()).build()).getId();
        get("/api/food/recipes/" + foreign, resident, 403);
        post("/api/food/recipes/" + foreign + "/comments", resident, "{\"text\":\"hi\"}", 403);
        post("/api/food/recipes", resident, "{\"id\":" + foreign + ",\"title\":\"Mine\",\"communityId\":" + other.getId() + "}", 200)
                .andExpect(jsonPath("$.communityId").value(own.getId()));
        assertThat(recipes.findById(foreign).orElseThrow().getTitle()).isEqualTo("Secret");
    }

    @Test
    void groceryOrdersArePricedByTheServer() throws Exception {
        Long rice = grocery(own, "60");
        Long foreign = grocery(other, "60");
        String body = "{\"totalAmount\":1,\"paymentStatus\":\"PAID\",\"status\":\"DELIVERED\",\"items\":[{\"groceryItemId\":%d,\"itemName\":\"x\",\"quantity\":%d,\"price\":0}]}";
        post("/api/food/grocery/orders", resident, body.formatted(foreign, 1), 403);
        post("/api/food/grocery/orders", resident, body.formatted(rice, -1), 400);
        String created = post("/api/food/grocery/orders", resident, body.formatted(rice, 3), 200)
                .andExpect(jsonPath("$.totalAmount").value(180))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andReturn().getResponse().getContentAsString();
        String path = "/api/food/grocery/orders/" + com.jayway.jsonpath.JsonPath.read(created, "$.id");
        get(path, neighbour, 403);
        get(path, foreignAdmin, 403);
        get(path, admin, 200);
        call(HttpMethod.PATCH, path + "/status", foreignAdmin, "{\"status\":\"DELIVERED\"}", 403);
        get("/api/food/grocery/items/" + foreign, resident, 403);
        call(HttpMethod.PUT, "/api/food/grocery/items/" + foreign, admin, "{\"name\":\"x\",\"price\":1}", 403);
        post("/api/food/grocery/items", admin, "{\"name\":\"x\",\"price\":1,\"communityId\":" + other.getId() + "}", 403);
    }

    @Test
    void pantryItemsArePrivate() throws Exception {
        Long id = pantry.save(PantryItem.builder().userId(resident.getId()).name("Rice").quantity(1).unit("kg").build()).getId();
        String path = "/api/food/pantry/items/" + id;
        get(path, resident, 200);
        get(path, neighbour, 404);
        call(HttpMethod.PUT, path, neighbour, "{\"name\":\"x\"}", 404);
        call(HttpMethod.DELETE, path, admin, null, 404);
        post("/api/food/pantry/items", neighbour, "{\"id\":" + id + ",\"name\":\"Stolen\",\"quantity\":1,\"unit\":\"kg\"}", 200);
        assertThat(pantry.findById(id).orElseThrow().getUserId()).isEqualTo(resident.getId());
        call(HttpMethod.DELETE, path, resident, null, 204);
    }

    @Test
    void subscriptionsAreControlledByTheSubscriber() throws Exception {
        FoodRestaurant mine = restaurant(own, owner, "APPROVED");
        String plan = "{\"name\":\"Tiffin\",\"price\":100,\"planType\":\"DAILY\",\"restaurantId\":" + mine.getId() + "}";
        post("/api/food/subscriptions/plans", resident, plan, 403);
        post("/api/food/subscriptions/plans", owner, plan, 200);
        Long planId = plans.findByRestaurantIdAndActiveTrue(mine.getId()).get(0).getId();
        get("/api/food/subscriptions/plans", resident, 200).andExpect(jsonPath("$.length()").value(1));
        get("/api/food/subscriptions/plans", outsider, 200).andExpect(jsonPath("$.length()").value(0));
        get("/api/food/subscriptions/plans/" + planId, outsider, 403);
        post("/api/food/subscriptions", outsider, "{\"planId\":" + planId + "}", 403);
        String created = post("/api/food/subscriptions", resident, "{\"planId\":" + planId + "}", 200)
                .andReturn().getResponse().getContentAsString();
        String path = "/api/food/subscriptions/" + com.jayway.jsonpath.JsonPath.read(created, "$.id");
        call(HttpMethod.PATCH, path + "/cancel", neighbour, null, 403);
        call(HttpMethod.PATCH, path + "/cancel", resident, null, 200);
        call(HttpMethod.PATCH, path + "/resume", resident, null, 409);
    }

    @Test
    void groupOrdersAreRunByTheirOrganizer() throws Exception {
        Long id = groupOrders.save(GroupOrder.builder().communityId(own.getId()).organizerId(owner.getId()).title("Mangoes")
                .category("FRUIT").itemName("Mango").unitPrice(BigDecimal.TEN).minQuantity(2).status("OPEN").totalCommitted(0)
                .closesAt(OffsetDateTime.now().plusDays(1)).build()).getId();
        String path = "/api/group-orders/" + id;
        get(path, resident, 200);
        get(path, outsider, 403);
        get(path + "/updates", outsider, 403);
        post(path + "/join", outsider, "{\"quantity\":1}", 403);
        post(path + "/join", resident, "{\"quantity\":-4}", 400);
        post(path + "/join", resident, "{\"quantity\":2}", 200);
        post(path + "/close", resident, "{\"finalUnitPrice\":9}", 403);
        post(path + "/cancel", resident, "{\"reason\":\"spite\"}", 403);
        post(path + "/cancel", foreignAdmin, "{\"reason\":\"spite\"}", 403);
        post(path + "/cancel", owner, "{\"reason\":\"no stock\"}", 200);
    }

    @Test
    void basketHandoverNeedsTheDeliverySideAndTheBuyersCode() throws Exception {
        String number = "DB-T-" + SEQ.incrementAndGet();
        basketOrders.save(DailyBasketOrder.builder().orderNumber(number).buyerId(resident.getId()).communityId(own.getId())
                .handoverOtp("123456").qrToken("TKN-" + number).subtotalAmount(BigDecimal.TEN).totalAmount(BigDecimal.TEN).build());
        String lookup = "/api/v1/daily-basket/orders/lookup?query=" + number;
        get(lookup, neighbour, 403);
        get(lookup, foreignAdmin, 403);
        get(lookup, admin, 200).andExpect(jsonPath("$.handoverOtp").isEmpty()).andExpect(jsonPath("$.qrToken").isEmpty());

        String verify = "/api/v1/daily-basket/handover/verify";
        String good = "{\"orderNumber\":\"" + number + "\",\"handoverOtp\":\"123456\"}";
        post(verify, neighbour, good, 403);
        post(verify, admin, "{\"orderNumber\":\"" + number + "\",\"handoverOtp\":\"000000\"}", 400);
        post(verify, admin, good, 200).andExpect(jsonPath("$.status").value("DELIVERED"));
        post(verify, admin, good, 409);
    }

    @Test
    void basketPricesComeFromTheCatalogue() throws Exception {
        String product = "P" + SEQ.incrementAndGet();
        productConfigs.save(FreshFoodProductConfig.builder().productId(product).name("Idli batter")
                .category(FoodCategory.BATTER).unitPrice(new BigDecimal("75")).build());
        post("/api/v1/daily-basket/items", resident, "{\"productId\":\"" + product + "\",\"unitPrice\":1,\"quantity\":1}", 200)
                .andExpect(jsonPath("$.unitPrice").value(75));
        post("/api/v1/daily-basket/items", resident, "{\"productId\":\"made-up\",\"unitPrice\":1,\"quantity\":1}", 400);
        get("/api/v1/daily-basket", user("MEMBER", null), 403);
    }

    @Test
    void freshProductListsStayInTheCommunity() throws Exception {
        get("/api/v1/fresh/products?communityId=" + other.getId(), resident, 403);
        get("/api/v1/fresh/products?communityId=" + own.getId(), resident, 200);
        get("/api/v1/fresh/products?communityId=" + own.getId(), platformAdmin, 200);
    }

    private FoodRestaurant restaurant(Community community, AppUser ownedBy, String status) {
        return restaurants.save(FoodRestaurant.builder().name("Kitchen").cuisineType("INDIAN")
                .communityId(community.getId()).ownerId(ownedBy.getId()).status(status).build());
    }

    private Long menuItem(FoodRestaurant restaurant, String price) {
        return menuItems.save(MenuItem.builder().name("Dish").price(new BigDecimal(price)).restaurant(restaurant).build()).getId();
    }

    private DiningEvent event(Community community, int spots) {
        return events.save(DiningEvent.builder().title("Dinner").eventType("POTLUCK").eventDate(LocalDateTime.now().plusDays(1))
                .maxSpots(spots).communityId(community.getId()).build());
    }

    private Long grocery(Community community, String price) {
        return groceryItems.save(GroceryItem.builder().name("Rice").category("GRAINS").unit("kg")
                .price(new BigDecimal(price)).communityId(community.getId()).build()).getId();
    }
}
