package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * DynamoDB implementation of {@link ShipmentRepository}. The table and both GSIs are pre-created by
 * the environment; never create them here. Use {@code GetItem} and {@code Query} only — no
 * {@code Scan}.
 *
 * <ul>
 *   <li>partition key {@code shipmentRef};</li>
 *   <li>{@code manifest-index}: partition key {@code manifestNo} (duplicate check);</li>
 *   <li>{@code carrier-dispatch-index}: partition key {@code carrierId}, sort key {@code dispatchDate}.</li>
 * </ul>
 *
 * <p>implement the five methods — see CW2 spec §4.2 and Appendix D.
 */
@Repository
@Profile("!inmemory")
public class DynamoShipmentRepository implements ShipmentRepository {

    static final String MANIFEST_INDEX = "manifest-index";
    static final String CARRIER_DISPATCH_INDEX = "carrier-dispatch-index";
    private static final Logger log = LoggerFactory.getLogger(DynamoShipmentRepository.class);

    private final DynamoDbClient dynamo;
    private final String table;
    private final ManifestMapper mapper;

    public DynamoShipmentRepository(DynamoDbClient dynamo, DispatchProperties properties, ManifestMapper mapper) {
        this.dynamo = dynamo;
        this.table = properties.shipments().table();
        this.mapper = mapper;
    }

    @Override
    public void put(ShipmentItem item) {
        dynamo.putItem(PutItemRequest.builder()
            .tableName(table)
            .item(mapper.toItem(item))
            .conditionExpression("attribute_not_exists(shipmentRef)")
            .build());
        log.info("Item put in dynamo");
    }

    @Override
    public Optional<ShipmentItem> get(String shipmentRef) {
         GetItemResponse response = dynamo.getItem(GetItemRequest.builder()
            .tableName(table)
            .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef)))
            .consistentRead(true)
            .build());
         if (response.hasItem()) {
             return Optional.of(mapper.fromItem(response.item()));
         } else {
             return Optional.empty();
         }
    }

    @Override
    public boolean manifestExists(String manifestNo) {
        return dynamo.query(QueryRequest.builder()
                .tableName(table)
                .indexName(MANIFEST_INDEX)
                .keyConditionExpression("manifestNo = :c")
                .expressionAttributeValues(Map.of(":c", AttributeValue.fromS(manifestNo)))
                .build())
            .count() > 0;
    }

    @Override
    public List<ShipmentItem> listByCarrier(String carrierId) {
        return dynamo.query(QueryRequest.builder()
                .tableName(table)
                .indexName(CARRIER_DISPATCH_INDEX)
                .keyConditionExpression("carrierId = :c")
                .expressionAttributeValues(Map.of(":c", AttributeValue.fromS(carrierId)))
                .build())
            .items().stream().map(mapper::fromItem).toList();
    }

    @Override
    public void remove(String shipmentRef) {
        dynamo.deleteItem(DeleteItemRequest.builder().tableName(table)
                .key(Map.of("shipmentRef", AttributeValue.fromS(shipmentRef))).build());
    }
}
