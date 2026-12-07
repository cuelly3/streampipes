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

package org.apache.streampipes.export.overview;

import org.apache.streampipes.model.staticproperty.CollectionStaticProperty;
import org.apache.streampipes.model.staticproperty.FreeTextStaticProperty;
import org.apache.streampipes.model.staticproperty.OneOfStaticProperty;
import org.apache.streampipes.model.staticproperty.Option;
import org.apache.streampipes.model.staticproperty.SecretStaticProperty;
import org.apache.streampipes.model.staticproperty.StaticProperty;
import org.apache.streampipes.model.staticproperty.StaticPropertyAlternative;
import org.apache.streampipes.model.staticproperty.StaticPropertyAlternatives;
import org.apache.streampipes.model.staticproperty.StaticPropertyGroup;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

public class AdapterConfigFlattenerTest {

  private AdapterConfigFlattener flattener;

  @BeforeEach
  public void setUp() {
    flattener = new AdapterConfigFlattener();
  }

  /**
   * Test 1: Secret is never in values(), no "encrypted" key.
   */
  @Test
  public void testSecretNeverInValues() {
    var secret = new SecretStaticProperty("password", "Password", "The password");
    secret.setValue("s3cr3t");

    var freeText = new FreeTextStaticProperty("host", "Host", "Hostname");
    freeText.setValue("localhost");

    var config = List.<StaticProperty>of(freeText, secret);
    var values = flattener.values(config);

    Assertions.assertTrue(values.containsKey("host"), "host should be in values");
    Assertions.assertFalse(values.containsKey("password"), "secret should NOT be in values");
    Assertions.assertFalse(values.containsKey("encrypted"), "no 'encrypted' key should be emitted");
    Assertions.assertEquals(1, values.size());
  }

  /**
   * Test 2: Only the SELECTED alternative's nested values appear in values().
   */
  @Test
  public void testOnlySelectedAlternativeValues() {
    var altA = new StaticPropertyAlternative("alt-a", "Alt A", "");
    var nestedA = new FreeTextStaticProperty("nested-a", "Nested A", "");
    nestedA.setValue("valueA");
    altA.setStaticProperty(nestedA);
    altA.setSelected(true);

    var altB = new StaticPropertyAlternative("alt-b", "Alt B", "");
    var nestedB = new FreeTextStaticProperty("nested-b", "Nested B", "");
    nestedB.setValue("valueB");
    altB.setStaticProperty(nestedB);
    altB.setSelected(false);

    var alternatives = new StaticPropertyAlternatives("access-mode", "Access Mode", "");
    alternatives.setAlternatives(List.of(altA, altB));

    var config = List.<StaticProperty>of(alternatives);
    var values = flattener.values(config);

    Assertions.assertTrue(values.containsKey("access-mode"), "access-mode key should be present");
    Assertions.assertEquals("alt-a", values.get("access-mode"));
    Assertions.assertTrue(values.containsKey("nested-a"), "nested-a should be present (selected)");
    Assertions.assertFalse(values.containsKey("nested-b"), "nested-b should NOT be present (not selected)");
  }

  /**
   * Test 3: keys() lists nested keys of ALL alternatives (not just selected).
   */
  @Test
  public void testKeysIncludesAllAlternatives() {
    var altA = new StaticPropertyAlternative("alt-a", "Alt A", "");
    var nestedA = new FreeTextStaticProperty("nested-a", "Nested A", "");
    altA.setStaticProperty(nestedA);
    altA.setSelected(true);

    var altB = new StaticPropertyAlternative("alt-b", "Alt B", "");
    var nestedB = new FreeTextStaticProperty("nested-b", "Nested B", "");
    altB.setStaticProperty(nestedB);
    altB.setSelected(false);

    var alternatives = new StaticPropertyAlternatives("access-mode", "Access Mode", "");
    alternatives.setAlternatives(List.of(altA, altB));

    var config = List.<StaticProperty>of(alternatives);
    var keys = flattener.keys(config);
    var keyNames = keys.stream().map(k -> k.getInternalName()).toList();

    Assertions.assertTrue(keyNames.contains("access-mode"), "access-mode should be a key");
    Assertions.assertTrue(keyNames.contains("nested-a"), "nested-a should be a key (all alternatives)");
    Assertions.assertTrue(keyNames.contains("nested-b"), "nested-b should be a key (all alternatives)");
  }

  /**
   * Test 4: Group members are flattened without prefix.
   */
  @Test
  public void testGroupMembersFlattenedWithoutPrefix() {
    var member1 = new FreeTextStaticProperty("host", "Host", "");
    member1.setValue("localhost");
    var member2 = new FreeTextStaticProperty("port", "Port", "");
    member2.setValue("1883");

    var group = new StaticPropertyGroup("conn-settings", "Connection Settings", "");
    group.setStaticProperties(List.of(member1, member2));

    var config = List.<StaticProperty>of(group);
    var values = flattener.values(config);

    Assertions.assertFalse(values.containsKey("conn-settings"), "group itself should NOT be a key");
    Assertions.assertTrue(values.containsKey("host"), "host should be flattened into result");
    Assertions.assertTrue(values.containsKey("port"), "port should be flattened into result");
    Assertions.assertEquals("localhost", values.get("host"));
    Assertions.assertEquals("1883", values.get("port"));
  }

  /**
   * Test 5: Collection becomes "[n items]".
   */
  @Test
  public void testCollectionBecomesItemCount() {
    var col = new CollectionStaticProperty();
    col.setInternalName("items");
    col.setLabel("Items");
    var members = new ArrayList<StaticProperty>();
    members.add(new FreeTextStaticProperty("item1", "Item 1", ""));
    members.add(new FreeTextStaticProperty("item2", "Item 2", ""));
    col.setMembers(members);

    var config = List.<StaticProperty>of(col);
    var values = flattener.values(config);

    Assertions.assertTrue(values.containsKey("items"), "items key should be present");
    Assertions.assertEquals("[2 items]", values.get("items"));
  }

  /**
   * Test 6: One-of emits option internalName, fallback to name.
   */
  @Test
  public void testOneOfEmitsOptionInternalNameOrFallback() {
    // Case 1: option has internalName
    var optWithInternal = new Option("Label A", "internal-a");
    optWithInternal.setSelected(true);

    var ofs1 = new OneOfStaticProperty("choice1", "Choice 1", "");
    ofs1.setOptions(List.of(optWithInternal));

    var values1 = flattener.values(List.of(ofs1));
    Assertions.assertEquals("internal-a", values1.get("choice1"),
        "Should use internalName when present");

    // Case 2: option has no internalName, fallback to name
    var optNoInternal = new Option("Label B");
    optNoInternal.setSelected(true);

    var ofs2 = new OneOfStaticProperty("choice2", "Choice 2", "");
    ofs2.setOptions(List.of(optNoInternal));

    var values2 = flattener.values(List.of(ofs2));
    Assertions.assertEquals("Label B", values2.get("choice2"),
        "Should fallback to name when internalName is null");
  }

  /**
   * Test 7: Null config returns empty map and empty list.
   */
  @Test
  public void testNullConfigReturnsEmpty() {
    var values = flattener.values(null);
    Assertions.assertNotNull(values);
    Assertions.assertTrue(values.isEmpty());

    var keys = flattener.keys(null);
    Assertions.assertNotNull(keys);
    Assertions.assertTrue(keys.isEmpty());
  }
}
