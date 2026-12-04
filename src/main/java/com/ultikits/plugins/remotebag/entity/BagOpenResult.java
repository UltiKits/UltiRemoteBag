package com.ultikits.plugins.remotebag.entity;

import com.ultikits.plugins.remotebag.enums.AccessMode;
import com.ultikits.plugins.remotebag.enums.LockType;
import com.ultikits.plugins.remotebag.text.BagKeys;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import lombok.Data;
import net.kyori.adventure.audience.Audience;

import org.jetbrains.annotations.Nullable;

/**
 * 背包打开结果实体
 * 封装尝试打开背包的结果信息
 * 
 * @author wisdomme
 * @version 1.0.0
 */
@Data
public class BagOpenResult {
    
    /**
     * 是否成功打开
     */
    private final boolean success;
    
    /**
     * 访问模式（成功时有效）
     */
    @Nullable
    private final AccessMode accessMode;
    
    /**
     * Which notice the holder of the result is shown (read-only or blocked), or {@code null} for an
     * edit-mode result, which shows none. The text itself comes from the language file when it is
     * rendered by {@link #sendTo(BagText, Audience)}, in each recipient's language.
     */
    @Nullable
    private final Notice notice;
    
    /**
     * 现有锁信息（被阻止时提供）
     */
    @Nullable
    private final BagLockInfo existingLock;
    
    /**
     * 私有构造函数
     */
    private BagOpenResult(boolean success, AccessMode accessMode, Notice notice, BagLockInfo existingLock) {
        this.success = success;
        this.accessMode = accessMode;
        this.notice = notice;
        this.existingLock = existingLock;
    }

    /** The notice a result carries; each names one language-file entry. */
    public enum Notice {
        /** The owner is using the page, so it opens read-only. */
        READ_ONLY_IN_USE,
        /** An admin holds the page, so it does not open. */
        BLOCKED_BY_ADMIN,
        /** The owner holds the page, so it does not open. */
        BLOCKED_IN_USE,
        /** Another server sharing the database is editing the page, so it opens read-only (UltiKits/UltiRemoteBag#54). */
        READ_ONLY_OTHER_SERVER,
        /** The page's edit claim could not be read or written, so it opens read-only (UltiKits/UltiRemoteBag#54). */
        READ_ONLY_CLAIM_FAILED,
        /**
         * The page's last changes on this server are still being written (a save the database did not answer is
         * kept and retried), so it opens read-only and shows them (UltiKits/UltiRemoteBag#54).
         */
        READ_ONLY_SAVE_PENDING;

        /** The message this notice shows. */
        public String messageKey() {
            switch (this) {
                case READ_ONLY_IN_USE:
                    return "bag_read_only_in_use";
                case BLOCKED_BY_ADMIN:
                    return "bag_blocked_by_admin";
                case READ_ONLY_OTHER_SERVER:
                    return "bag_read_only_other_server";
                case READ_ONLY_CLAIM_FAILED:
                    return "bag_read_only_claim_failed";
                case READ_ONLY_SAVE_PENDING:
                    return "bag_read_only_save_pending";
                default:
                    return "bag_blocked_in_use";
            }
        }
    }
    
    /**
     * 创建编辑模式成功结果
     * 
     * @return 编辑模式的成功结果
     */
    public static BagOpenResult editMode() {
        return new BagOpenResult(true, AccessMode.EDIT, null, null);
    }
    
    /**
     * 创建只读模式结果
     * 
     * @param ownerLock 所有者锁信息
     * @return 只读模式的结果
     */
    public static BagOpenResult readOnlyMode(BagLockInfo ownerLock) {
        return new BagOpenResult(true, AccessMode.READ_ONLY, Notice.READ_ONLY_IN_USE, ownerLock);
    }
    
    /**
     * Read-only because another server sharing the database is editing the page (UltiKits/UltiRemoteBag#54).
     *
     * @return the read-only result with the other-server notice
     */
    public static BagOpenResult readOnlyElsewhere() {
        return new BagOpenResult(true, AccessMode.READ_ONLY, Notice.READ_ONLY_OTHER_SERVER, null);
    }

    /**
     * Read-only because the page's edit claim could not be read or written (UltiKits/UltiRemoteBag#54).
     *
     * @return the read-only result with the claim-failed notice
     */
    public static BagOpenResult readOnlyClaimFailed() {
        return new BagOpenResult(true, AccessMode.READ_ONLY, Notice.READ_ONLY_CLAIM_FAILED, null);
    }

    /**
     * Read-only because this server is still writing the page's last changes (UltiKits/UltiRemoteBag#54).
     *
     * @return the read-only result with the save-pending notice
     */
    public static BagOpenResult readOnlySavePending() {
        return new BagOpenResult(true, AccessMode.READ_ONLY, Notice.READ_ONLY_SAVE_PENDING, null);
    }

    /**
     * 创建被阻止的结果
     * 
     * @param lock 阻止的锁信息
     * @return 被阻止的结果
     */
    public static BagOpenResult blocked(BagLockInfo lock) {
        Notice notice = lock.getLockType() == LockType.ADMIN ? Notice.BLOCKED_BY_ADMIN : Notice.BLOCKED_IN_USE;
        return new BagOpenResult(false, null, notice, lock);
    }

    /**
     * Sends the notice this result carries, in the recipient's language, with the lock holder's name filled
     * in. An edit-mode result carries no notice and sends nothing. The holder's name goes in as a value, so
     * it stays as written.
     *
     * @param text     this module's message helper
     * @param audience who is told
     */
    public void sendTo(BagText text, Audience audience) {
        if (notice == null) {
            return;
        }
        String holder = existingLock == null ? "" : String.valueOf(existingLock.getHolderName());
        // 6.x filled {PLAYER} after reading the text, so notices whose text names no player sent none.
        // The catalogue declares its placeholders, so pass the holder only where the message asks for one.
        if (BagKeys.placeholders(BagKeys.key(notice.messageKey())).isEmpty()) {
            text.send(audience, notice.messageKey());
        } else {
            text.send(audience, notice.messageKey(), holder);
        }
    }
    
    /**
     * 判断是否为编辑模式
     * 
     * @return 如果是编辑模式返回 true
     */
    public boolean isEditMode() {
        return success && accessMode == AccessMode.EDIT;
    }
    
    /**
     * 判断是否为只读模式
     * 
     * @return 如果是只读模式返回 true
     */
    public boolean isReadOnlyMode() {
        return success && accessMode == AccessMode.READ_ONLY;
    }
}
