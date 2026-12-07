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

import org.apache.streampipes.model.export.OverviewConfigKey;
import org.apache.streampipes.model.staticproperty.AnyStaticProperty;
import org.apache.streampipes.model.staticproperty.CodeInputStaticProperty;
import org.apache.streampipes.model.staticproperty.CollectionStaticProperty;
import org.apache.streampipes.model.staticproperty.ColorPickerStaticProperty;
import org.apache.streampipes.model.staticproperty.FileStaticProperty;
import org.apache.streampipes.model.staticproperty.FreeTextStaticProperty;
import org.apache.streampipes.model.staticproperty.MappingPropertyNary;
import org.apache.streampipes.model.staticproperty.MappingPropertyUnary;
import org.apache.streampipes.model.staticproperty.OneOfStaticProperty;
import org.apache.streampipes.model.staticproperty.RuntimeResolvableGroupStaticProperty;
import org.apache.streampipes.model.staticproperty.RuntimeResolvableTreeInputStaticProperty;
import org.apache.streampipes.model.staticproperty.SecretStaticProperty;
import org.apache.streampipes.model.staticproperty.SlideToggleStaticProperty;
import org.apache.streampipes.model.staticproperty.StaticProperty;
import org.apache.streampipes.model.staticproperty.StaticPropertyAlternative;
import org.apache.streampipes.model.staticproperty.StaticPropertyAlternatives;
import org.apache.streampipes.model.staticproperty.StaticPropertyGroup;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class AdapterConfigFlattener {

  /**
   * Walk a static-property list and return a flat key→value map in declaration order.
   * On duplicate key, first wins. A null config returns an empty map.
   * SecretStaticProperty values are never emitted.
   */
  public Map<String, Object> values(List<StaticProperty> config) {
    var result = new LinkedHashMap<String, Object>();
    if (config == null) {
      return result;
    }
    collectValues(config, result);
    return result;
  }

  private void collectValues(List<StaticProperty> props, Map<String, Object> out) {
    if (props == null) {
      return;
    }
    for (var sp : props) {
      collectValue(sp, out);
    }
  }

  private void collectValue(StaticProperty sp, Map<String, Object> out) {
    if (sp instanceof SecretStaticProperty) {
      // never emit anything for secrets
      return;
    } else if (sp instanceof FreeTextStaticProperty fts) {
      var v = fts.getValue();
      if (v != null && !v.isBlank()) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof CodeInputStaticProperty cis) {
      var v = cis.getValue();
      if (v != null && !v.isBlank()) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof ColorPickerStaticProperty cps) {
      var v = cps.getSelectedColor();
      if (v != null && !v.isBlank()) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof SlideToggleStaticProperty sts) {
      out.putIfAbsent(sp.getInternalName(), sts.isSelected());
    } else if (sp instanceof OneOfStaticProperty ofs) {
      // OneOfStaticProperty and RuntimeResolvableOneOfStaticProperty both extend here
      if (ofs.getOptions() != null) {
        ofs.getOptions().stream()
            .filter(o -> o.isSelected())
            .findFirst()
            .ifPresent(selected -> {
              var key = selected.getInternalName() != null ? selected.getInternalName() : selected.getName();
              out.putIfAbsent(sp.getInternalName(), key);
            });
      }
    } else if (sp instanceof AnyStaticProperty asy) {
      // AnyStaticProperty and RuntimeResolvableAnyStaticProperty both extend here
      if (asy.getOptions() != null) {
        var selectedNames = asy.getOptions().stream()
            .filter(o -> o.isSelected())
            .map(o -> o.getInternalName() != null ? o.getInternalName() : o.getName())
            .toList();
        out.putIfAbsent(sp.getInternalName(), selectedNames);
      }
    } else if (sp instanceof StaticPropertyAlternatives spa) {
      var alternatives = spa.getAlternatives();
      if (alternatives != null) {
        alternatives.stream()
            .filter(alt -> Boolean.TRUE.equals(alt.getSelected()))
            .findFirst()
            .ifPresent(selected -> {
              out.putIfAbsent(sp.getInternalName(), selected.getInternalName());
              if (selected.getStaticProperty() != null) {
                collectValue(selected.getStaticProperty(), out);
              }
            });
      }
    } else if (sp instanceof RuntimeResolvableGroupStaticProperty rrgsp) {
      collectValues(rrgsp.getStaticProperties(), out);
    } else if (sp instanceof StaticPropertyGroup spg) {
      collectValues(spg.getStaticProperties(), out);
    } else if (sp instanceof RuntimeResolvableTreeInputStaticProperty tis) {
      out.putIfAbsent(sp.getInternalName(), tis.getSelectedNodesInternalNames());
    } else if (sp instanceof FileStaticProperty fps) {
      var v = fps.getLocationPath();
      if (v != null && !v.isBlank()) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof MappingPropertyUnary mpu) {
      var v = mpu.getSelectedProperty();
      if (v != null) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof MappingPropertyNary mpn) {
      var v = mpn.getSelectedProperties();
      if (v != null) {
        out.putIfAbsent(sp.getInternalName(), v);
      }
    } else if (sp instanceof CollectionStaticProperty csp) {
      var members = csp.getMembers();
      var size = members == null ? 0 : members.size();
      out.putIfAbsent(sp.getInternalName(), "[" + size + " items]");
    }
    // anything else: skip
  }

  /**
   * Walk ALL alternatives (not just selected) and return a deduplicated list of config keys.
   * usedCount is set to 0 here — the manager computes it.
   */
  public List<OverviewConfigKey> keys(List<StaticProperty> config) {
    var result = new LinkedHashMap<String, OverviewConfigKey>();
    if (config == null) {
      return new ArrayList<>();
    }
    collectKeys(config, result);
    return new ArrayList<>(result.values());
  }

  private void collectKeys(List<StaticProperty> props, Map<String, OverviewConfigKey> out) {
    if (props == null) {
      return;
    }
    for (var sp : props) {
      collectKey(sp, out);
    }
  }

  private void collectKey(StaticProperty sp, Map<String, OverviewConfigKey> out) {
    if (sp instanceof StaticPropertyAlternatives spa) {
      // Contributes its own key
      out.putIfAbsent(sp.getInternalName(), buildKey(spa, false));
      // Then recurse into ALL alternatives' nested static property
      var alternatives = spa.getAlternatives();
      if (alternatives != null) {
        for (StaticPropertyAlternative alt : alternatives) {
          if (alt.getStaticProperty() != null) {
            collectKey(alt.getStaticProperty(), out);
          }
        }
      }
    } else if (sp instanceof StaticPropertyAlternative alt) {
      // Not a key itself; recurse into nested property
      if (alt.getStaticProperty() != null) {
        collectKey(alt.getStaticProperty(), out);
      }
    } else if (sp instanceof RuntimeResolvableGroupStaticProperty rrgsp) {
      // Not a key itself; recurse into members
      collectKeys(rrgsp.getStaticProperties(), out);
    } else if (sp instanceof StaticPropertyGroup spg) {
      // Not a key itself; recurse into members
      collectKeys(spg.getStaticProperties(), out);
    } else if (sp instanceof SecretStaticProperty) {
      out.putIfAbsent(sp.getInternalName(), buildKey(sp, true));
    } else {
      out.putIfAbsent(sp.getInternalName(), buildKey(sp, false));
    }
  }

  private OverviewConfigKey buildKey(StaticProperty sp, boolean secret) {
    var key = new OverviewConfigKey();
    key.setInternalName(sp.getInternalName());
    key.setLabel(sp.getLabel());
    key.setType(sp.getStaticPropertyType());
    key.setSecret(secret);
    key.setUsedCount(0);
    return key;
  }
}
