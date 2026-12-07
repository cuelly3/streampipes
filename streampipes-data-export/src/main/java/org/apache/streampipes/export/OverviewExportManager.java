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

import org.apache.streampipes.export.overview.AdapterConfigFlattener;
import org.apache.streampipes.model.ResourceMetadata;
import org.apache.streampipes.model.connect.adapter.AdapterDescription;
import org.apache.streampipes.model.dashboard.DashboardModel;
import org.apache.streampipes.model.dataset.DataExplorerWidgetModel;
import org.apache.streampipes.model.export.AdapterOverviewEntry;
import org.apache.streampipes.model.export.ChartOverviewEntry;
import org.apache.streampipes.model.export.DashboardOverviewEntry;
import org.apache.streampipes.model.export.OverviewConfigKeyGroup;
import org.apache.streampipes.model.export.OverviewConfigMode;
import org.apache.streampipes.model.export.OverviewExport;
import org.apache.streampipes.model.export.OverviewExportRequest;
import org.apache.streampipes.model.export.OverviewResourceType;
import org.apache.streampipes.model.export.PipelineOverviewEntry;
import org.apache.streampipes.model.pipeline.Pipeline;
import org.apache.streampipes.resource.management.SpResourceManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;


public class OverviewExportManager {

  private static final AdapterConfigFlattener flattener = new AdapterConfigFlattener();

  public static OverviewExport getOverviewExport(SpResourceManager rm, OverviewExportRequest req) {
    var overview = new OverviewExport();
    overview.setGeneratedAt(System.currentTimeMillis());

    var configMode = req.getConfigurationMode() != null ? req.getConfigurationMode() : OverviewConfigMode.NONE;
    overview.setConfigurationMode(configMode);

    var resources = req.getResources();

    if (resources != null && resources.contains(OverviewResourceType.ADAPTERS)) {
      overview.setAdapters(collectAdapters(rm, req, configMode));
    } else {
      overview.setAdapters(null);
    }

    if (resources != null && resources.contains(OverviewResourceType.PIPELINES)) {
      overview.setPipelines(collectPipelines(rm));
    } else {
      overview.setPipelines(null);
    }

    if (resources != null && resources.contains(OverviewResourceType.DASHBOARDS)) {
      overview.setDashboards(collectDashboards(rm));
    } else {
      overview.setDashboards(null);
    }

    if (resources != null && resources.contains(OverviewResourceType.CHARTS)) {
      overview.setCharts(collectCharts(rm));
    } else {
      overview.setCharts(null);
    }

    return overview;
  }

  public static List<OverviewConfigKeyGroup> getConfigKeyCatalog(SpResourceManager rm) {
    var adapters = rm.manageAdapters().getDb().findAll();

    // Group adapters by appId
    var byAppId = adapters.stream()
        .collect(Collectors.groupingBy(AdapterDescription::getAppId));

    // Build a name lookup from installed adapter descriptions
    var descriptionNameMap = new LinkedHashMap<String, String>();
    rm.manageAdapterDescriptions().getDb().findAll()
        .forEach(desc -> descriptionNameMap.put(desc.getAppId(), desc.getName()));

    var groups = new ArrayList<OverviewConfigKeyGroup>();

    for (var entry : byAppId.entrySet()) {
      var appId = entry.getKey();
      var adapterList = entry.getValue();

      var group = new OverviewConfigKeyGroup();
      group.setAppId(appId);
      group.setName(descriptionNameMap.getOrDefault(appId, appId));
      group.setAdapterCount(adapterList.size());

      // Merge keys across adapters, deduplicating by internalName (first wins)
      var mergedKeys = new LinkedHashMap<String, org.apache.streampipes.model.export.OverviewConfigKey>();
      for (var adapter : adapterList) {
        var adapterKeys = flattener.keys(adapter.getConfig());
        for (var key : adapterKeys) {
          mergedKeys.putIfAbsent(key.getInternalName(), key);
        }
      }

      // Compute usedCount per key
      for (var key : mergedKeys.values()) {
        int usedCount = 0;
        for (var adapter : adapterList) {
          var vals = flattener.values(adapter.getConfig());
          if (vals.containsKey(key.getInternalName())) {
            usedCount++;
          }
        }
        key.setUsedCount(usedCount);
      }

      group.setKeys(new ArrayList<>(mergedKeys.values()));
      groups.add(group);
    }

    // Sort groups by name case-insensitive
    groups.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));

    return groups;
  }

  private static List<AdapterOverviewEntry> collectAdapters(SpResourceManager rm,
                                                             OverviewExportRequest req,
                                                             OverviewConfigMode configMode) {
    return rm.manageAdapters().getDb().findAll().stream()
        .map(adapter -> toAdapterEntry(rm, adapter, req, configMode))
        .collect(Collectors.toList());
  }

  private static List<PipelineOverviewEntry> collectPipelines(SpResourceManager rm) {
    return rm.managePipelines().getDb().findAll().stream()
        .map(pipeline -> toPipelineEntry(rm, pipeline))
        .collect(Collectors.toList());
  }

  private static List<DashboardOverviewEntry> collectDashboards(SpResourceManager rm) {
    return rm.manageDashboards().getDb().findAll().stream()
        .map(dashboard -> toDashboardEntry(rm, dashboard))
        .collect(Collectors.toList());
  }

  private static List<ChartOverviewEntry> collectCharts(SpResourceManager rm) {
    return rm.manageCharts().getDb().findAll().stream()
        .map(chart -> toChartEntry(rm, chart))
        .collect(Collectors.toList());
  }

  private static AdapterOverviewEntry toAdapterEntry(SpResourceManager rm,
                                                      AdapterDescription adapter,
                                                      OverviewExportRequest req,
                                                      OverviewConfigMode configMode) {
    var entry = new AdapterOverviewEntry();
    entry.setId(adapter.getElementId());
    entry.setName(adapter.getName());
    entry.setOwner(findAdapterOwner(rm, adapter));
    entry.setCreatedAt(adapter.getCreatedAt());
    entry.setAdapterType(adapter.getAppId());
    entry.setRunning(adapter.isRunning());

    Map<String, Object> configuration;
    switch (configMode) {
      case NONE -> configuration = null;
      case ALL -> configuration = flattener.values(adapter.getConfig());
      case SELECTED -> {
        var allValues = flattener.values(adapter.getConfig());
        var includedConfigs = req.getIncludedConfigs();
        List<String> allowedKeys = includedConfigs != null
            ? includedConfigs.getOrDefault(adapter.getAppId(), List.of())
            : List.of();
        configuration = new LinkedHashMap<>();
        for (var key : allowedKeys) {
          if (allValues.containsKey(key)) {
            configuration.put(key, allValues.get(key));
          }
        }
      }
      default -> configuration = null;
    }
    entry.setConfiguration(configuration);

    return entry;
  }

  private static PipelineOverviewEntry toPipelineEntry(SpResourceManager rm, Pipeline pipeline) {
    var entry = new PipelineOverviewEntry();
    entry.setId(pipeline.getPipelineId());
    entry.setName(pipeline.getName());
    entry.setOwner(findOwner(rm, pipeline.getPipelineId()));
    entry.setCreatedAt(pipeline.getCreatedAt());
    entry.setRunning(pipeline.isRunning());
    return entry;
  }

  private static DashboardOverviewEntry toDashboardEntry(SpResourceManager rm,
                                                          DashboardModel dashboard) {
    var entry = new DashboardOverviewEntry();
    entry.setId(dashboard.getElementId());
    entry.setName(dashboard.getName());
    entry.setOwner(findOwner(rm, dashboard.getElementId()));
    entry.setCreatedAt(getCreatedAt(dashboard.getMetadata()));
    entry.setWidgetCount(dashboard.getWidgets() == null ? 0 : dashboard.getWidgets().size());
    return entry;
  }

  private static ChartOverviewEntry toChartEntry(SpResourceManager rm,
                                                  DataExplorerWidgetModel chart) {
    var entry = new ChartOverviewEntry();
    entry.setId(chart.getElementId());
    entry.setName(extractWidgetTitle(chart));
    entry.setOwner(findOwner(rm, chart.getElementId()));
    entry.setCreatedAt(getCreatedAt(chart.getMetadata()));
    entry.setWidgetType(chart.getWidgetType());
    return entry;
  }

  private static String extractWidgetTitle(DataExplorerWidgetModel chart) {
    return Optional.ofNullable(chart.getBaseAppearanceConfig())
        .map(config -> config.get("widgetTitle"))
        .map(Object::toString)
        .orElse(chart.getElementId());
  }

  private static Long getCreatedAt(ResourceMetadata metadata) {
    return metadata == null ? null : metadata.getCreatedAtEpochMs();
  }

  private static String findAdapterOwner(SpResourceManager rm, AdapterDescription adapter) {
    var owner = findOwner(rm, adapter.getElementId());
    if (owner == null && adapter.getCorrespondingDataStreamElementId() != null) {
      owner = findOwner(rm, adapter.getCorrespondingDataStreamElementId());
    }
    return owner;
  }

  private static String findOwner(SpResourceManager rm, String resourceId) {
    var permissions = rm.managePermissions().findForObjectId(resourceId);
    if (permissions.isEmpty()) {
      return null;
    }
    var ownerSid = permissions.get(0).getOwnerSid();
    var principal = rm.manageUsers().getPrincipalById(ownerSid);
    return principal != null ? principal.getUsername() : ownerSid;
  }
}
