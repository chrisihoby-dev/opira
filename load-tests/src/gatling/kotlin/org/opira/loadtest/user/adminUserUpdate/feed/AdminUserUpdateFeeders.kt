package org.opira.loadtest.user.adminUserUpdate.feed

import org.opira.loadtest.common.cleanup.LoadTestCleanupHelper
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

private const val TEST_USER_PREFIX = "loadtest_updated_user_"
private const val TEST_EMAIL_DOMAIN = "@opira.test"
private const val UUID_TAKE_LENGTH = 8
private const val DEFAULT_SEED_POOL_SIZE = 1000

object AdminUserUpdateFeeders {
    private val counter = AtomicInteger(0)

    fun createAdminUserUpdateFeeder(poolSize: Int = DEFAULT_SEED_POOL_SIZE): Iterator<Map<String, Any>> =
        generateSequence {
            val nextIndex = (counter.incrementAndGet() % poolSize) + 1
            val updateId = counter.get()
            val uniqueUuid = UUID.randomUUID().toString().take(UUID_TAKE_LENGTH)
            mapOf(
                "userId" to LoadTestCleanupHelper.generateDeterministicUserId(nextIndex),
                "updateUsername" to "$TEST_USER_PREFIX${nextIndex}_$updateId",
                "updateEmail" to "loadtest_upd_${nextIndex}_$uniqueUuid$TEST_EMAIL_DOMAIN",
                "updateFirstName" to "UpdatedLoad",
                "updateLastName" to "Tester-$nextIndex",
                "updatePhone" to "+155501$nextIndex",
                "updateAddress" to "$nextIndex Performance Way",
                "updatePicture" to "https://avatars.example.com/u/$nextIndex.png",
                "updateRoles" to """["user", "admin"]"""
            )
        }.iterator()
}
