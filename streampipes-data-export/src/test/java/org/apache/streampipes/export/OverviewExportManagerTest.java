/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package org.apache.streampipes.export;

import org.apache.streampipes.model.connect.adapter.AdapterDescription;
import org.apache.streampipes.model.export.OverviewConfigMode;
import org.apache.streampipes.model.export.OverviewExportRequest;
import org.apache.streampipes.model.export.OverviewResourceType;
import org.apache.streampipes.model.staticproperty.FreeTextStaticProperty;
import org.apache.streampipes.model.staticproperty.OneOfStaticProperty;
import org.apache.streampipes.model.staticproperty.Option;
import org.apache.streampipes.model.staticproperty.SecretStaticProperty;
import org.apache.streampipes.model.staticproperty.StaticProperty;
import org.apache.streampipes.resource.management.SpResourceManager;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;

public class OverviewExportManagerTest {

  private SpResourceManager rm;

  @BeforeEach
  public void setUp() {
    rm = Mockito.mock(SpResourceManager.class, Mockito.RETURNS_DEEP_STUBS);

    // Default stubs: empty lists for everything except adapters
    Mockito.when(rm.managePipelines().getDb().findAll()).thenReturn(List.of());
    Mockito.when(rm.manageDashboards().getDb().findAll()).thenReturn(List.of());
    Mockito.when(rm.manageCharts().getDb().findAll()).thenReturn(List.of());
    Mockito.when(rm.manageAdapterDescriptions().getDb().findAll()).thenReturn(List.of());
    Mockito.when(rm.managePermissions().findForObjectId(Mockito.anyString())).thenReturn(List.of());
  }

  private AdapterDescription makeAdapter(String elementId, String appId, List<StaticProperty> config) {
    var adapter = new AdapterDescription();
    adapter.setElementId(elementId);
    adapter.setAppId(appId);
    adapter.setName("Adapter " + elementId);
    adapter.setConfig(config);
    return adapter;
  }

  private FreeTextStaticProperty freeText(String internalName, String value) {
    var sp = new FreeTextStaticProperty(internalName, internalName, "");
    sp.setValue(value);
    return sp;
  }

  private OneOfStaticProperty oneOf(String internalName, String selectedInternalName) {
    var sp = new OneOfStaticProperty(internalName, internalName, "");
    var opt = new Option(selectedInternalName, selectedInternalName);
    opt.setSelected(true);
    sp.setOptions(List.of(opt));
    return sp;
  }

  /**
   * Test 1: SELECTED with {"app.mqtt": ["access-mode"]} exports access-mode for MQTT adapter
   * but NOT for app.kafka adapter that also has access-mode.
   */
  @Test
  public void testSelectedFiltersToSpecificAppId() {
    var mqttAdapter = makeAdapter("mqtt-1", "app.mqtt",
        List.of(oneOf("access-mode", "unauthenticated"), freeText("broker-url", "tcp://localhost:1883")));
    var kafkaAdapter = makeAdapter("kafka-1", "app.kafka",
        List.of(oneOf("access-mode", "plaintext"), freeText("bootstrap-servers", "localhost:9092")));

    Mockito.when(rm.manageAdapters().getDb().findAll()).thenReturn(List.of(mqttAdapter, kafkaAdapter));

    var req = new OverviewExportRequest();
    req.setResources(EnumSet.of(OverviewResourceType.ADAPTERS));
    req.setConfigurationMode(OverviewConfigMode.SELECTED);
    req.setIncludedConfigs(Map.of("app.mqtt", List.of("access-mode")));

    var result = OverviewExportManager.getOverviewExport(rm, req);

    var adapters = result.getAdapters();
    Assertions.assertNotNull(adapters);
    Assertions.assertEquals(2, adapters.size());

    var mqttEntry = adapters.stream().filter(a -> a.getAdapterType().equals("app.mqtt")).findFirst().orElseThrow();
    var kafkaEntry = adapters.stream().filter(a -> a.getAdapterType().equals("app.kafka")).findFirst().orElseThrow();

    // MQTT: access-mode should be present (it's in includedConfigs for app.mqtt)
    Assertions.assertNotNull(mqttEntry.getConfiguration());
    Assertions.assertTrue(mqttEntry.getConfiguration().containsKey("access-mode"),
        "MQTT adapter should have access-mode in configuration");
    Assertions.assertFalse(mqttEntry.getConfiguration().containsKey("broker-url"),
        "MQTT adapter should NOT have broker-url (not in selectedKeys)");

    // Kafka: app.kafka is NOT in includedConfigs, so configuration should be empty map
    Assertions.assertNotNull(kafkaEntry.getConfiguration());
    Assertions.assertFalse(kafkaEntry.getConfiguration().containsKey("access-mode"),
        "Kafka adapter should NOT have access-mode (app.kafka not in includedConfigs)");
  }

  /**
   * Test 2: NONE sets configuration == null.
   */
  @Test
  public void testNoneSetsConfigurationNull() {
    var adapter = makeAdapter("mqtt-1", "app.mqtt",
        List.of(freeText("broker-url", "tcp://localhost:1883")));
    Mockito.when(rm.manageAdapters().getDb().findAll()).thenReturn(List.of(adapter));

    var req = new OverviewExportRequest();
    req.setResources(EnumSet.of(OverviewResourceType.ADAPTERS));
    req.setConfigurationMode(OverviewConfigMode.NONE);

    var result = OverviewExportManager.getOverviewExport(rm, req);

    var entry = result.getAdapters().get(0);
    Assertions.assertNull(entry.getConfiguration(), "NONE mode should set configuration to null");
  }

  /**
   * Test 3: ALL contains everything except secrets.
   */
  @Test
  public void testAllContainsEverythingExceptSecrets() {
    var secret = new SecretStaticProperty("password", "Password", "");
    secret.setValue("s3cr3t");
    var adapter = makeAdapter("mqtt-1", "app.mqtt",
        List.of(freeText("broker-url", "tcp://localhost:1883"), secret));
    Mockito.when(rm.manageAdapters().getDb().findAll()).thenReturn(List.of(adapter));

    var req = new OverviewExportRequest();
    req.setResources(EnumSet.of(OverviewResourceType.ADAPTERS));
    req.setConfigurationMode(OverviewConfigMode.ALL);

    var result = OverviewExportManager.getOverviewExport(rm, req);

    var entry = result.getAdapters().get(0);
    Assertions.assertNotNull(entry.getConfiguration());
    Assertions.assertTrue(entry.getConfiguration().containsKey("broker-url"),
        "ALL mode should include broker-url");
    Assertions.assertFalse(entry.getConfiguration().containsKey("password"),
        "ALL mode should NOT include secrets");
  }

  /**
   * Test 4: Resource types not requested are null in result.
   */
  @Test
  public void testNonRequestedResourceTypesAreNull() {
    Mockito.when(rm.manageAdapters().getDb().findAll()).thenReturn(List.of());

    var req = new OverviewExportRequest();
    // Only request ADAPTERS
    req.setResources(EnumSet.of(OverviewResourceType.ADAPTERS));
    req.setConfigurationMode(OverviewConfigMode.NONE);

    var result = OverviewExportManager.getOverviewExport(rm, req);

    Assertions.assertNotNull(result.getAdapters(), "Adapters should be non-null (requested)");
    Assertions.assertNull(result.getPipelines(), "Pipelines should be null (not requested)");
    Assertions.assertNull(result.getDashboards(), "Dashboards should be null (not requested)");
    Assertions.assertNull(result.getCharts(), "Charts should be null (not requested)");
  }

  /**
   * Test 5: Catalog has correct adapterCount/usedCount, sorted by name, falls back to appId
   * when no description installed.
   */
  @Test
  public void testCatalogAdapterCountUsedCountSortingAndFallback() {
    // Two MQTT adapters, one Kafka adapter
    var mqtt1 = makeAdapter("mqtt-1", "app.mqtt",
        List.of(oneOf("access-mode", "unauthenticated"),
            freeText("broker-url", "tcp://host1:1883")));
    var mqtt2 = makeAdapter("mqtt-2", "app.mqtt",
        List.of(oneOf("access-mode", "authenticated"),
            freeText("broker-url", "tcp://host2:1883")));
    var kafka1 = makeAdapter("kafka-1", "app.kafka",
        List.of(freeText("bootstrap-servers", "localhost:9092")));

    Mockito.when(rm.manageAdapters().getDb().findAll()).thenReturn(List.of(mqtt1, mqtt2, kafka1));

    // Only MQTT has a description installed; kafka falls back to appId
    var mqttDesc = new AdapterDescription();
    mqttDesc.setAppId("app.mqtt");
    mqttDesc.setName("MQTT Adapter");

    Mockito.when(rm.manageAdapterDescriptions().getDb().findAll()).thenReturn(List.of(mqttDesc));

    var catalog = OverviewExportManager.getConfigKeyCatalog(rm);

    // Should have 2 groups: Kafka and MQTT (sorted case-insensitively: app.kafka < MQTT Adapter)
    Assertions.assertEquals(2, catalog.size());

    // After sorting: "app.kafka" comes before "MQTT Adapter" alphabetically
    var kafkaGroup = catalog.get(0);
    var mqttGroup = catalog.get(1);

    Assertions.assertEquals("app.kafka", kafkaGroup.getName(),
        "Kafka should fall back to appId as name");
    Assertions.assertEquals(1, kafkaGroup.getAdapterCount());

    Assertions.assertEquals("MQTT Adapter", mqttGroup.getName(),
        "MQTT should use description name");
    Assertions.assertEquals(2, mqttGroup.getAdapterCount());

    // usedCount: access-mode is set in both MQTT adapters
    var accessModeKey = mqttGroup.getKeys().stream()
        .filter(k -> k.getInternalName().equals("access-mode"))
        .findFirst();
    Assertions.assertTrue(accessModeKey.isPresent());
    Assertions.assertEquals(2, accessModeKey.get().getUsedCount(),
        "access-mode should have usedCount=2 (both MQTT adapters have it)");

    // broker-url is set in both MQTT adapters
    var brokerUrlKey = mqttGroup.getKeys().stream()
        .filter(k -> k.getInternalName().equals("broker-url"))
        .findFirst();
    Assertions.assertTrue(brokerUrlKey.isPresent());
    Assertions.assertEquals(2, brokerUrlKey.get().getUsedCount());

    // Kafka group: bootstrap-servers usedCount=1
    var bootstrapKey = kafkaGroup.getKeys().stream()
        .filter(k -> k.getInternalName().equals("bootstrap-servers"))
        .findFirst();
    Assertions.assertTrue(bootstrapKey.isPresent());
    Assertions.assertEquals(1, bootstrapKey.get().getUsedCount());
  }
}
