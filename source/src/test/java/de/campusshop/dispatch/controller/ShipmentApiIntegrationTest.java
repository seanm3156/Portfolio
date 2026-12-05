package de.campusshop.dispatch.controller;

import de.campusshop.dispatch.dto.ShipmentRecord;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives the whole API in-process with the {@code inmemory} profile (in-memory S3 and DynamoDB
 * replacements) and simulated tariffs, so no Docker is needed.
 */
@SpringBootTest(properties = "tariff-service.mode=simulation")
@ActiveProfiles("inmemory")
@AutoConfigureMockMvc
class ShipmentApiIntegrationTest {

    @Autowired
    private MockMvc mvc;

    private final String rawManifest = ("""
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
            }""");

    @Test
    void healthIsUp() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void registerReadListAndDelete() throws Exception {
        MvcResult result = mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON)
                .content(rawManifest.getBytes(StandardCharsets.UTF_8))).andExpect(status().isCreated()).andReturn();
        JSONObject shipmentRecord = new JSONObject(result.getResponse().getContentAsString());
        mvc.perform(get("/shipments/{shipmentRef}", shipmentRecord.get("shipmentRef"))).andExpect(status().isOk());
        mvc.perform(get("/shipments/{shipmentRef}/manifest", shipmentRecord.get("shipmentRef"))).andExpect(status().isOk());
        mvc.perform(get("/carriers/{carrierId}/shipments", shipmentRecord.get("carrierId"))).andExpect(status().isOk());
        mvc.perform(delete("/shipments/{shipmentRef}", shipmentRecord.get("shipmentRef"))).andExpect(status().isNoContent());
        mvc.perform(get("/shipments/{shipmentRef}", shipmentRecord.get("shipmentRef"))).andExpect(status().isNotFound());
    }

    @Test
    void invalidManifestsAreRejected() throws Exception {
        JSONObject manifest = new JSONObject(rawManifest);
        manifest.getJSONObject("carrier").remove("carrierId");
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(manifest.toString().getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        manifest = new JSONObject(rawManifest);
        manifest.getJSONObject("carrier").put("contactEmail", "5");
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(manifest.toString().getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        manifest = new JSONObject(rawManifest);
        manifest.getJSONArray("parcels").remove(1);
        manifest.getJSONArray("parcels").remove(0);
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(manifest.toString().getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());

        manifest = new JSONObject(rawManifest);
        manifest.getJSONArray("parcels").getJSONObject(0).put("weightKg", "-1");
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON).content(manifest.toString().getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateManifestIsAConflict() throws Exception {
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON)
                .content(rawManifest.getBytes(StandardCharsets.UTF_8))).andExpect(status().isCreated());
        mvc.perform(post("/dispatch/manifests").contentType(MediaType.APPLICATION_JSON)
                .content(rawManifest.getBytes(StandardCharsets.UTF_8))).andExpect(status().isConflict());

    }
}
