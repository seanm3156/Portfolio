package de.campusshop.dispatch.repository;


import de.campusshop.dispatch.config.DispatchProperties;
import de.campusshop.dispatch.mapper.ManifestMapper;
import de.campusshop.dispatch.model.ShipmentItem;
import de.campusshop.dispatch.model.ShipmentState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.CreateTableRequest;
import software.amazon.awssdk.services.dynamodb.model.GlobalSecondaryIndex;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.Projection;
import software.amazon.awssdk.services.dynamodb.model.ProjectionType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.s3.S3Client;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 *
 */
class LocalStackTest {

    private static final String BUCKET = "test-bucket";
    private static final String TABLE = "test-table";

    private static LocalStackContainer localstack;
    private static S3Client s3;
    private static DynamoDbClient dynamo;

    private static boolean dockerAvailable() {
        try {
            return DockerClientFactory.instance().isDockerAvailable();
        } catch (Throwable t) {
            return false;
        }
    }

    @BeforeAll
    static void setUp() {
        assumeTrue(dockerAvailable(), "Docker not available — skipping LocalStack cloud test");
        localstack = new LocalStackContainer(DockerImageName.parse("localstack/localstack:3"))
                .withServices(LocalStackContainer.Service.S3, LocalStackContainer.Service.DYNAMODB);
        localstack.start();

        StaticCredentialsProvider creds = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(localstack.getAccessKey(), localstack.getSecretKey()));
        Region region = Region.of(localstack.getRegion());

        s3 = S3Client.builder().endpointOverride(localstack.getEndpoint()).region(region)
                .credentialsProvider(creds).forcePathStyle(true).build();
        s3.createBucket(b -> b.bucket(BUCKET));

        dynamo = DynamoDbClient.builder().endpointOverride(localstack.getEndpoint()).region(region)
                .credentialsProvider(creds).build();
        createTable();
    }

    @AfterAll
    static void tearDown() {
        if (s3 != null) {
            s3.close();
        }
        if (dynamo != null) {
            dynamo.close();
        }
        if (localstack != null) {
            localstack.stop();
        }
    }

    private static AttributeDefinition attr(String name) {
        return AttributeDefinition.builder().attributeName(name).attributeType(ScalarAttributeType.S).build();
    }

    private static GlobalSecondaryIndex gsi(String name, String hash, String range) {
        List<KeySchemaElement> keys = new ArrayList<>();
        keys.add(KeySchemaElement.builder().attributeName(hash).keyType(KeyType.HASH).build());
        if (range != null) {
            keys.add(KeySchemaElement.builder().attributeName(range).keyType(KeyType.RANGE).build());
        }
        return GlobalSecondaryIndex.builder().indexName(name).keySchema(keys)
                .projection(Projection.builder().projectionType(ProjectionType.ALL).build()).build();
    }

    private static void createTable() {
        dynamo.createTable(CreateTableRequest.builder()
                .tableName(TABLE)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .attributeDefinitions(attr("shipmentRef"), attr("manifestNo"), attr("carrierId"),
                        attr("dispatchDate"))
                .keySchema(KeySchemaElement.builder().attributeName("shipmentRef").keyType(KeyType.HASH).build())
                .globalSecondaryIndexes(
                        gsi("manifest-index", "manifestNo", null),
                        gsi("carrier-dispatch-index", "carrierId", "dispatchDate"))
                .build());
        dynamo.waiter().waitUntilTableExists(b -> b.tableName(TABLE));
    }
    ManifestMapper mapper = new ManifestMapper();
    DispatchProperties props = new DispatchProperties(new DispatchProperties.Archive(BUCKET),
            new DispatchProperties.Shipments(TABLE), new DispatchProperties.Aws(localstack.getEndpoint().toString(), localstack.getRegion(), localstack.getAccessKey(), localstack.getSecretKey()));

    private S3ManifestArchive archive() {
        return new S3ManifestArchive(s3, props);
    }

    private DynamoShipmentRepository shipments() {
        return new DynamoShipmentRepository(dynamo, props, mapper);
    }

    private final byte[] rawManifest = ("""
            {
                "manifestNo": "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                "carrier": {
                    "carrierId": "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b",
                    "name": "Campus Couriers",
                    "contactEmail": "ops@campus-couriers.example"
                },
                "dispatchDate": "2026-11-20",
                "originWarehouse": "EDI-01",
                "parcels": [
                    { "tariffCode": "TRF-1", "weightKg": 2.5 },
                    { "tariffCode": "TRF-2", "weightKg": 0.8 }
                ],
                "carrierInternalNotes": "must be preserved in the archived manifest"
            }""").getBytes(StandardCharsets.UTF_8);

    @Test
    void importRoundTripThroughS3AndDynamoDb() {
        String shipmentRef = UUID.randomUUID().toString();
        String carrierId = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";
        String key = ManifestKeys.keyFor(carrierId, shipmentRef);
        ShipmentItem item = new ShipmentItem(shipmentRef, "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                carrierId, LocalDate.parse("2026-11-20"), Instant.now(),
                ShipmentState.REGISTERED, 3, BigDecimal.ONE, key);
        shipments().put(item);
        Optional<ShipmentItem> shipmentItem = shipments().get(shipmentRef);
        assertThat(shipmentItem.isPresent()).isTrue();
        assertThat(shipmentItem.get()).isEqualTo(item);

        archive().archive(key, rawManifest);
        Optional<byte[]> newRawArchive = archive().fetch(key);
        assertThat(newRawArchive.isPresent()).isTrue();
        assertThat(newRawArchive.get()).isEqualTo(rawManifest);
        shipments().remove(item.shipmentRef());
        archive().remove(key);
    }

    @Test
    void deleteS3AndDynamo() {
        String shipmentRef = UUID.randomUUID().toString();
        String carrierId = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";
        String key = ManifestKeys.keyFor(carrierId, shipmentRef);
        ShipmentItem item = new ShipmentItem(shipmentRef, "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                carrierId, LocalDate.parse("2026-11-20"), Instant.now(),
                ShipmentState.REGISTERED, 3, BigDecimal.ONE, key);
        shipments().put(item);
        shipments().remove(item.shipmentRef());
        Optional<ShipmentItem> shipmentItem = shipments().get(shipmentRef);
        assertThat(shipmentItem.isPresent()).isFalse();

        archive().archive(key, rawManifest);
        archive().remove(key);
        Optional<byte[]> newRawArchive = archive().fetch(key);
        assertThat(newRawArchive.isPresent()).isFalse();
    }

    @Test
    void dynamoListByCarrier() {
        String shipmentRef = UUID.randomUUID().toString();
        String carrierId = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";
        String key = ManifestKeys.keyFor(carrierId, shipmentRef);
        ShipmentItem item = new ShipmentItem(shipmentRef, "4b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                carrierId, LocalDate.parse("2020-11-20"), Instant.now(),
                ShipmentState.REGISTERED, 3, BigDecimal.ONE, key);
        ShipmentItem item2 = new ShipmentItem(UUID.randomUUID().toString(), "5b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                carrierId, LocalDate.parse("2026-11-24"), Instant.now(),
                ShipmentState.REGISTERED, 3, BigDecimal.ONE, key);
        shipments().put(item);
        shipments().put(item2);
        List<ShipmentItem> items = shipments().listByCarrier(carrierId);
        assertThat(items.getFirst().shipmentRef()).isEqualTo(item.shipmentRef());
        shipments().remove(item.shipmentRef());
        shipments().remove(item2.shipmentRef());
    }

    @Test
    void dynamoManifestExists() {
        String shipmentRef = UUID.randomUUID().toString();
        String carrierId = "9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b";
        String key = ManifestKeys.keyFor(carrierId, shipmentRef);
        ShipmentItem item = new ShipmentItem(shipmentRef, "6b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8",
                carrierId, LocalDate.parse("2020-11-20"), Instant.now(),
                ShipmentState.REGISTERED, 3, BigDecimal.ONE, key);
        assertThat(shipments().manifestExists("6b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8")).isFalse();
        shipments().put(item);
        assertThat(shipments().manifestExists("6b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8")).isTrue();
        shipments().remove(item.shipmentRef());
        assertThat(shipments().manifestExists("6b1d2c3e-5f60-4a71-8b92-a3b4c5d6e7f8")).isFalse();
    }

}
