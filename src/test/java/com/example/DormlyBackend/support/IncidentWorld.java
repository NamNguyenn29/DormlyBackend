package com.example.DormlyBackend.support;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;

/** The people and places one incident test plays with; see {@link IncidentApiTestSupport#world()}. */
public record IncidentWorld(
        BuildingNode buildingA, BuildingNode floor3, BuildingNode floor2,
        BuildingNode a301, BuildingNode a302, BuildingNode a201,
        BuildingNode buildingB, BuildingNode b101,
        User residentA301, User residentA302, User residentA201, User residentB101,
        User admin, User staff, User manager) {
}
