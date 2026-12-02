package com.example.DormlyBackend.service;

import com.example.DormlyBackend.entity.building.BuildingNode;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A snapshot of the building hierarchy, independent of node type levels. */
public final class BuildingTree {
    private final Map<UUID, Node> nodes = new HashMap<>();
    private final Map<UUID, List<UUID>> children = new HashMap<>();

    BuildingTree(List<BuildingNode> buildings) {
        for (BuildingNode building : buildings) {
            UUID parentId = building.getParent() == null ? null : building.getParent().getId();
            nodes.put(building.getId(), new Node(building.getName(), parentId, building.getMaxCapacity() != null && building.getMaxCapacity() > 0));
            children.computeIfAbsent(parentId, ignored -> new ArrayList<>()).add(building.getId());
        }
    }

    public boolean contains(UUID id) {
        return nodes.containsKey(id);
    }

    public String name(UUID id) {
        return nodes.get(id).name();
    }

    public boolean isRoom(UUID id) {
        return !children.containsKey(id) && nodes.get(id).hasCapacity();
    }

    public List<UUID> lineage(UUID id) {
        Set<UUID> path = new LinkedHashSet<>();
        while (id != null && nodes.containsKey(id) && path.add(id)) {
            id = nodes.get(id).parent();
        }
        return List.copyOf(path);
    }

    public List<String> path(UUID id) {
        List<String> names = new ArrayList<>(lineage(id).stream().map(this::name).toList());
        Collections.reverse(names);
        return names;
    }

    public Set<UUID> subtree(Iterable<UUID> roots) {
        var pending = new ArrayDeque<UUID>();
        roots.forEach(pending::add);
        var visited = new LinkedHashSet<UUID>();
        while (!pending.isEmpty()) {
            UUID next = pending.removeFirst();
            if (visited.add(next)) {
                pending.addAll(children.getOrDefault(next, List.of()));
            }
        }
        return visited;
    }

    private record Node(String name, UUID parent, boolean hasCapacity) {}
}
