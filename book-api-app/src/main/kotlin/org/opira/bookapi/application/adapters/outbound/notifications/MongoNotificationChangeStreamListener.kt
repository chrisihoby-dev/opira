package org.opira.bookapi.application.adapters.outbound.notifications

import com.mongodb.client.model.changestream.ChangeStreamDocument
import com.mongodb.client.model.changestream.OperationType
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import org.opira.bookapi.application.adapters.outbound.persistence.model.MongoNotification
import org.opira.bookapi.application.adapters.websocket.WebSocketNotificationSender
import org.opira.common.notifier.GlobalMessage
import org.opira.common.notifier.MessageType
import org.slf4j.LoggerFactory

/**
 * Background change stream listener that watches the MongoDB `notifications` collection.
 * When an INSERT event is detected on any pod, dispatches the notification to the local
 * [WebSocketNotificationSender]. If the user is connected to THIS pod, the frame is delivered in real-time.
 */
class MongoNotificationChangeStreamListener(
    database: MongoDatabase,
    private val notificationSender: WebSocketNotificationSender
) {
    private val collection = database.getCollection<MongoNotification>("notifications")
    private val logger = LoggerFactory.getLogger(javaClass)

    suspend fun startListening() {
        logger.info("Starting MongoDB Change Stream listener for notifications collection")
        try {
            collection.watch<MongoNotification>()
                .catch { e ->
                    if (e is CancellationException) throw e
                    logger.warn("MongoDB Change Stream watch failed or not supported in this environment: {}", e.message)
                }
                .collect { changeDoc: ChangeStreamDocument<MongoNotification> ->
                    if (changeDoc.operationType == OperationType.INSERT) {
                        val doc = changeDoc.fullDocument
                        if (doc != null) {
                            handleNotificationInsert(doc)
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            logger.warn("Change Stream listener exited with error: {}", e.message)
        }
    }

    private suspend fun handleNotificationInsert(doc: MongoNotification) {
        val globalMsg = GlobalMessage(
            text = doc.text,
            type = MessageType.valueOf(doc.type)
        )
        val delivered = notificationSender.send(doc.userId, globalMsg)
        if (delivered) {
            logger.debug("Delivered real-time notification {} via change stream to user {}", doc.notificationId, doc.userId)
        }
    }
}
