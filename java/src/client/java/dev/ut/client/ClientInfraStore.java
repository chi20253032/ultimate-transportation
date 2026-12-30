package dev.ut.client;

import dev.ut.network.InfraSyncPayload;

import java.util.List;

/** Client-side mirror of the server's infrastructure snapshot (rendering only). */
public final class ClientInfraStore {
    public static final ClientInfraStore INSTANCE = new ClientInfraStore();

    private volatile List<InfraSyncPayload.SignalEntry> signals = List.of();
    private volatile List<InfraSyncPayload.BoardEntry> boards = List.of();
    private volatile List<InfraSyncPayload.PlatformDoorEntry> platformDoors = List.of();

    private volatile List<InfraSyncPayload.CrossingEntry> crossings = List.of();
    private volatile List<InfraSyncPayload.LightEntry> lights = List.of();

    private ClientInfraStore() {
    }

    public void apply(InfraSyncPayload payload) {
        this.signals = payload.signals();
        this.boards = payload.boards();
        this.platformDoors = payload.platformDoors();
        this.crossings = payload.crossings();
        this.lights = payload.lights();
    }

    /** Forget everything (item 1: no stale infra across worlds). */
    public void clear() {
        this.signals = List.of();
        this.boards = List.of();
        this.platformDoors = List.of();
        this.crossings = List.of();
        this.lights = List.of();
    }

    public List<InfraSyncPayload.SignalEntry> signals() {
        return signals;
    }

    public List<InfraSyncPayload.BoardEntry> boards() {
        return boards;
    }

    public List<InfraSyncPayload.CrossingEntry> crossings() {
        return crossings;
    }

    public List<InfraSyncPayload.LightEntry> lights() {
        return lights;
    }

    public List<InfraSyncPayload.PlatformDoorEntry> platformDoors() {
        return platformDoors;
    }
}
