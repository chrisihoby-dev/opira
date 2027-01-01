# Distributed Real-Time Notification Architecture

This document provides visual architectural references for how real-time WebSocket notifications are synchronized across multiple Kubernetes pods.

---

## 1. System Component Topology

![Distributed Real-Time Notification Flow in Kubernetes](./multi_pod_architecture.jpg)

### Architecture Highlights
* **Pod-Local Memory Isolation**: Each Kubernetes pod maintains its own in-memory `NotificationSessionRegistry` for active TCP sockets connected directly to that pod.
* **Cluster Presence**: The `user_presence` collection in MongoDB acts as the single source of truth for user availability across all pods, maintained via 10-second heartbeat pulses. A connection without a pulse for 45 seconds no longer counts.
* **Inter-Pod Pub/Sub**: The `notifications` collection in MongoDB serves as the distributed message bus using MongoDB Change Streams. Each notification says which pod stored it (`storedBy`): that pod shows it on its own connections, and the others relay it to theirs, so a connection gets it once. A change stream needs a replica set.

---

## 2. Step-by-Step Cross-Pod Delivery Sequence

![Cross-Pod Real-Time Notification Sequence](./cross_pod_sequence.jpg)

### Sequence Breakdown
1. **Connect & Presence**:
   * Mobile client connects to **Pod 1**.
   * Pod 1 registers the socket in its local memory map and writes an active presence record to MongoDB.
   * Pod 1 pulses a heartbeat to MongoDB every 10 seconds.
2. **Event Trigger**:
   * An Admin performs an update action routed to **Pod 2**.
   * Pod 2 persists the new notification to the `notifications` collection, then sends it to the user's connections that it holds itself (none here).
   * Pod 2 sends a push notification only if `user_presence` shows the user connected to no pod: live or push, never both.
3. **Cluster Broadcast**:
   * MongoDB's Oplog fires an `INSERT` Change Stream event received by every other active pod. The pod that stored the notification leaves its own out.
4. **Real-Time Delivery**:
   * **Pod 1** receives the Change Stream event, locates the user's socket in its local memory, and delivers the WebSocket frame to the user's device in real-time.
   * Other pods without matching local sockets simply ignore the event.
   * The frame is the same JSON as in the notification history, under the same id, so the app can mark it as read.
5. **Interruptions**:
   * When MongoDB restarts, each pod opens its change stream again after 5 seconds.
   * What was stored in between is not shown live. It is in the history, which the app loads each time it connects.
