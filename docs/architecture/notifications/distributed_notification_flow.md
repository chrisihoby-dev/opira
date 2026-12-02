# Distributed Real-Time Notification Architecture

This document provides visual architectural references for how real-time WebSocket notifications are synchronized across multiple Kubernetes pods.

---

## 1. System Component Topology

![Distributed Real-Time Notification Flow in Kubernetes](./multi_pod_architecture.jpg)

### Architecture Highlights
* **Pod-Local Memory Isolation**: Each Kubernetes pod maintains its own in-memory `NotificationSessionRegistry` for active TCP sockets connected directly to that pod.
* **Cluster Presence**: The `user_presence` collection in MongoDB acts as the single source of truth for user availability across all pods, maintained via 10-second heartbeat pulses.
* **Inter-Pod Pub/Sub**: The `notifications` collection in MongoDB serves as the distributed message bus using MongoDB Change Streams.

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
   * Pod 2 verifies the user is online via `user_presence` and persists the new notification to the `notifications` collection.
3. **Cluster Broadcast**:
   * MongoDB's Oplog fires an `INSERT` Change Stream event received by all active pods in the cluster.
4. **Real-Time Delivery**:
   * **Pod 1** receives the Change Stream event, locates the user's socket in its local memory, and delivers the WebSocket frame to the user's device in real-time.
   * Other pods without matching local sockets simply ignore the event.
