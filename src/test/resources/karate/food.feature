Feature: Food & Fresh microservice API Karate verification

  Background:
    * url baseUrl

  Scenario: Unauthenticated food cart/orders fail 401/403 and authenticated resident accesses food/fresh routes
    * configure headers = null
    Given path '/api/food/cart'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/api/food/cart'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/food/dining/events'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/food/chefs'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/food/grocery/items'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200

    Given path '/api/food/pantry/items'
    And header Authorization = 'Bearer ' + residentToken
    When method GET
    Then status 200
