package com.resq;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Sends invalidation events only; clients re-fetch data through the normal authorized API. */
@Service
public class LiveUpdateService {
    private final CopyOnWriteArrayList<Client> clients = new CopyOnWriteArrayList<>();

    public SseEmitter connect(User user) {
        SseEmitter emitter = new SseEmitter(0L); // no server-side timeout; client reconnects on disconnect
        Client client = new Client(user.id, user.role, emitter);
        clients.add(client);
        emitter.onCompletion(() -> clients.remove(client));
        emitter.onTimeout(() -> clients.remove(client));
        emitter.onError(error -> clients.remove(client));
        send(client, "connected");
        return emitter;
    }

    /** New incident: admins see all; the signed-in reporter sees their own report. */
    public void incidentChanged(Long reporterId) {
        publish(c -> "admin".equals(c.role) || (reporterId != null && reporterId.equals(c.userId)), "incidents");
    }

    /** Task status or assignment changed: admins and the affected NGO see a refresh event. */
    public void taskChanged(Long ngoId) {
        publish(c -> "admin".equals(c.role) || ("ngo".equals(c.role) && ngoId.equals(c.userId)), "tasks");
    }

    /** Admin-issued alerts are visible to every signed-in role. */
    public void alertChanged() {
        publish(c -> true, "alerts");
    }

    private void publish(Predicate<Client> audience, String topic) {
        for (Client client : clients) {
            if (audience.test(client)) send(client, topic);
        }
    }

    private void send(Client client, String topic) {
        try {
            client.emitter.send(SseEmitter.event()
                    .name("refresh")
                    .data(Map.of("topic", topic, "at", Instant.now().toString())));
        } catch (IOException | IllegalStateException ex) {
            clients.remove(client);
            client.emitter.complete();
        }
    }

    private record Client(Long userId, String role, SseEmitter emitter) {}
}