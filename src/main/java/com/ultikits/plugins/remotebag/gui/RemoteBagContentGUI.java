package com.ultikits.plugins.remotebag.gui;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;
import com.ultikits.plugins.remotebag.entity.BagOpenResult;
import com.ultikits.plugins.remotebag.enums.AccessMode;
import com.ultikits.plugins.remotebag.service.BagEditClaimService;
import com.ultikits.plugins.remotebag.service.BagLockService;
import com.ultikits.plugins.remotebag.service.BagEditClaimService.PageWrite;
import com.ultikits.plugins.remotebag.service.PageRoom;
import com.ultikits.plugins.remotebag.service.RemoteBagService;
import com.ultikits.plugins.remotebag.text.BagText;
import com.ultikits.plugins.remotebag.util.ItemReturns;
import com.ultikits.plugins.remotebag.util.SoundUtil;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.scheduling.TaskHandle;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Ack;
import com.ultikits.ultitools.ui.BindingMode;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.CommitOutcome;
import com.ultikits.ultitools.ui.ContainerChange;
import com.ultikits.ultitools.ui.ContainerSnapshot;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.ContainerState;
import com.ultikits.ultitools.ui.Disposition;
import com.ultikits.ultitools.ui.EndOutcome;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.StoreAnswer;
import com.ultikits.ultitools.ui.TransferDecision;
import com.ultikits.ultitools.ui.TransferKind;
import com.ultikits.ultitools.ui.TransferRequest;
import com.ultikits.ultitools.ui.UiResult;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One bag page, shown and edited through the framework's UI service (UltiTools-API 7.8.0).
 *
 * <p><b>One page, one container, written on every change.</b> The page's items live in one framework
 * {@link SlotContainer}: a {@code STORAGE} container of {@value RemoteBagConfig#MAX_ADDRESSABLE_SLOTS} indexes
 * whose baseline is the stored page, with {@link Disposition#COMMIT} and a store that writes the page through
 * {@link BagEditClaimService}. Every box gesture the framework supports moves the real items on the spot, and the
 * first change of a page starts that page's one write; while the write runs the page refuses every further
 * transfer, and a page is never edited from a second copy of its items.
 *
 * <p><b>What a write's answer means.</b> The store answers only {@code Written} or {@code Unknown}: a definite
 * refusal must leave the container frozen rather than hand the framework a refund it would compute from a page
 * this server did not read. Everything else -- retrying the same frozen snapshot while the edit claim holds,
 * giving back the net put-ins once a write is proved refused, keeping a write and its claim through a database
 * that is not answering, the bounded write at module stop -- is {@link BagEditClaimService}'s, unchanged from 6.x
 * apart from being reached through this one seam.
 *
 * <p>A read-only window shows the same page through a {@code TEMPLATE} container bound {@link BindingMode#VIEW}:
 * the viewer sees the items, and no gesture moves them.
 *
 * <p>The static entry points ({@link #claimLost}, {@link #claimTroubled}, {@link #keptWriteSettled},
 * {@link #isPageOpenBy}, {@link #flushOpenEditPage}, {@link #saveOpenEditPageOnQuit},
 * {@link #keepOpenEditWindowsForDisable}, {@link #closeOpenWindow}) are how the lock service, the claim service
 * and the listeners reach the page a player is looking at; {@link #OPEN} answers "which page is this player
 * looking at", which 6.x asked of the GUI library's own registry.
 *
 * @author wisdomme
 * @version 3.0.0
 */
public final class RemoteBagContentGUI {

    /**
     * The content window each player on this server has open. A player has at most one, because the UI service
     * ends a player's open session when it shows them another; entries are removed by identity, so a late close
     * of an old window never drops a newer one.
     */
    private static final Map<UUID, RemoteBagContentGUI> OPEN = new ConcurrentHashMap<>();

    /**
     * Windows whose viewer explicitly clicked toolbar Save for a still-pending {@code writeId}, keyed by
     * {@code writeId} so closing the window while still online still delivers the outcome without touching the closed GUI.
     */
    private static final Map<Long, RemoteBagContentGUI> SAVE_REQUESTED_WINDOWS = new ConcurrentHashMap<>();

    /**
     * The pages of their own bag on which each online player's last change was refused. A page leaves when the player
     * opens it again and sees what it holds, or when a later change of it is stored: the notice of a refusal can come
     * after the page was opened again. {@code /bag save} can only be typed with the window closed, so the window's own
     * record of the refusal is gone by then.
     */
    private static final Map<UUID, Set<Integer>> REFUSED_PAGES = new ConcurrentHashMap<>();

    /** Content slots on one screen: every row of the window but the toolbar row, at most five rows of nine. */
    private static final int SLOTS_PER_SCREEN = RemoteBagConfig.PAGE_CAPACITY;
    /** The toolbar row's columns, laid out as 6.x laid them out. */
    private static final int BACK_COLUMN = 0;
    private static final int PREVIOUS_COLUMN = 1;
    private static final int REFRESH_COLUMN = 3;
    private static final int SAVE_COLUMN = 4;
    private static final int MODE_COLUMN = 5;
    private static final int NEXT_COLUMN = 7;
    private static final int CLOSE_COLUMN = 8;
    /**
     * How long a close, a Save or {@code /bag save} waits for the page's write. This is 6.x's main-thread
     * deadline for a save, kept: what does not answer in that time becomes a write the claim service keeps and
     * retries, and nothing about the page is lost by waiting longer here.
     */
    private static final long WAIT_FOR_WRITE_MILLIS = 2_000L;

    private final UltiToolsPlugin plugin;
    private final RemoteBagService bagService;
    private final BagLockService lockService;
    private final RemoteBagConfig config;
    private final BagText bagText;
    private final UiService ui;
    private final Scheduler scheduler;
    private final Player viewer;
    private final UUID ownerUuid;
    private final int pageNum;
    private final AccessMode accessMode;

    /** Layout and the timeout pair, captured once: a reload must not move an open window or split a container's pair. */
    private final int configuredCapacity;
    private final int slotsPerScreen;
    private final int rows;
    private final Duration commitTimeout;

    /** The page's items, as shown and as written. */
    private SlotContainer container;
    /** What this window read of the page, or what its last write stored; its next write is conditioned on it. */
    private volatile RemoteBagService.PageRead pageRead;
    /** Whether a change of the page can be stored, asked before it is made. */
    private final PageRoom room;
    /** The last page loaded for display, padded to the container's size for redraws. */
    private ItemStack[] shownContents;
    /** Slots the stored page holds that this server cannot read: shown as unusable, never written over. */
    private Set<Integer> damagedSlots = Set.of();
    /** The page's slots including any row retained because a stored item still occupies it. */
    private int effectiveCapacity;
    private int screen;

    /** The edit claim this window's session holds, recorded when it opened; {@code null} when it holds none. */
    private String claimToken;
    private boolean editRightsLost;
    /** Authoritative per-write status held by {@link BagEditClaimService} for the current or kept write. */
    private BagEditClaimService.WriteStatus activeWriteStatus;
    /** Write IDs whose save outcome ({@code msg_bag_saved}/{@code msg_save_failed}) has already been reported. */
    private final Set<Long> reportedOutcomeWriteIds = ConcurrentHashMap.newKeySet();
    /** Write IDs for which the viewer explicitly requested a Save confirmation. */
    private final Set<Long> saveRequestedWriteIds = ConcurrentHashMap.newKeySet();
    /** The page's own write gate: set before {@code commit()}, cleared once the answer has been applied. */
    private boolean writeInFlight;
    /** The page's write as the framework started it, or {@code null} while no write is running. */
    private CompletableFuture<CommitOutcome> inFlightCommit;
    /** Window-local IDs for commits without a claim status. Claim service IDs are positive. */
    private long fallbackWriteId;
    private GridSession session;
    private boolean ended;

    public RemoteBagContentGUI(Player viewer, UltiToolsPlugin plugin, UUID ownerUuid, int pageNum,
                               RemoteBagService bagService, BagLockService lockService, RemoteBagConfig config,
                               AccessMode accessMode, UiService ui, Scheduler scheduler, BagText bagText) {
        this.viewer = viewer;
        this.plugin = plugin;
        this.ownerUuid = ownerUuid;
        this.pageNum = pageNum;
        this.bagService = bagService;
        this.lockService = lockService;
        this.config = config;
        this.accessMode = accessMode;
        this.ui = ui;
        this.scheduler = scheduler;
        this.bagText = bagText;
        this.room = new PageRoom(bagService);
        this.configuredCapacity = config.getPageCapacity();
        this.slotsPerScreen = Math.min(configuredCapacity, SLOTS_PER_SCREEN);
        this.rows = this.slotsPerScreen / RemoteBagConfig.SLOTS_PER_ROW + 1;
        BagEditClaimService claims = lockService.getClaimService();
        // A page's write and its UI timeout are one pair: the write may spend what one storage call may spend, and
        // the container waits two seconds longer, at most ten minutes. Captured now, so a reload cannot leave a
        // long write with a short UI timeout, or the other way round.
        this.commitTimeout = claims == null ? Duration.ofSeconds(52) : claims.pageWriteCommitTimeout();
    }

    // ==================== Opening ====================

    /**
     * Reads the page, builds its container and shows it.
     *
     * @return false if the page could not be read, or could not be shown; nothing was written and no lock is kept
     */
    public boolean open() {
        BagEditClaimService claims = lockService.getClaimService();
        if (accessMode == AccessMode.EDIT && claims != null) {
            claimToken = claims.tokenOf(ownerUuid, pageNum);
        }
        if (!readPage(Load.OPEN)) {
            releaseLock();
            bagService.forgetUnlessOnline(ownerUuid);
            return false;
        }
        OPEN.put(viewer.getUniqueId(), this);
        SlotContainer built = null;
        try {
            built = accessMode == AccessMode.EDIT
                    ? ui.container(editableSpec(shownContents))
                    : readOnlyContainer(shownContents);
            container = built;
            session = ui.show(viewer, grid());
        } catch (RuntimeException e) {
            // The page is fine and the window is not: nothing has been written, so giving the page back is enough.
            plugin.getLogger().warn(e, bagText.log("log_bag_deserialize_failed")
                    + " (owner " + ownerUuid + ", page " + pageNum + ")");
            OPEN.remove(viewer.getUniqueId(), this);
            if (built != null) {
                built.end();
            }
            releaseLock();
            bagService.forgetUnlessOnline(ownerUuid);
            return false;
        }
        session.result().whenComplete(this::sessionSettled);
        if (!session.isOpen()) {
            // An offline viewer or an open the game refused: settle it now rather than keep a page for nobody.
            settleClose();
            return false;
        }
        forgetRefusal(viewer.getUniqueId(), ownerUuid, pageNum);
        SoundUtil.playOpenSound(viewer, config);
        return true;
    }

    /** Why the page is being read, which decides the message a failed read gives (6.x's answers, kept). */
    private enum Load { OPEN, REFRESH, REDRAW }

    /**
     * Reads the page from storage, or shows this server's kept write of it while that write is still going.
     *
     * @return false when there is nothing safe to show: the read failed, or the page cannot be decoded at all
     */
    private boolean readPage(Load load) {
        BagEditClaimService claims = lockService.getClaimService();
        ItemStack[] kept = claims == null || isEditable() ? null : claims.keptItems(ownerUuid, pageNum);
        if (kept != null) {
            // This server is still writing the page's last changes (a save the database did not answer): a view
            // shows them, not the older stored page. Read-only, so nothing is written from it.
            show(kept, Set.of());
            return true;
        }
        RemoteBagService.PageRead read;
        try {
            read = bagService.readPage(ownerUuid, pageNum);
        } catch (CompletionException e) {
            // An unknown page is never shown as an empty one, and a failed refresh keeps what it already showed.
            reportUnread(load);
            return false;
        }
        pageRead = read;
        if (read.getStatus() == RemoteBagService.PageStatus.UNREADABLE) {
            // Decided 2026-12-04: a page whose structure cannot be read at all does not open, so that no window
            // can write over a page it could not read. The stored bytes stay as they are.
            reportUnread(load);
            return false;
        }
        if (read.getStatus() == RemoteBagService.PageStatus.DAMAGED_SLOTS && accessMode == AccessMode.EDIT) {
            // Decided 2026-12-04: a page with a damaged slot can be looked at and not edited, good slots included,
            // so that closing it cannot write the damaged slot back as an empty one.
            downgradeToReadOnly();
            bagText.send(viewer, "message.damaged_page");
        }
        show(read.getItems(), read.getDamagedSlots());
        if (effectiveCapacity > configuredCapacity) {
            bagText.send(viewer, "msg_capacity_retained", String.valueOf(effectiveCapacity),
                    String.valueOf(configuredCapacity));
        }
        return true;
    }

    private void reportUnread(Load load) {
        SoundUtil.playErrorSound(viewer, config);
        bagText.send(viewer, switch (load) {
            case OPEN -> "msg_bag_load_failed";
            case REFRESH -> "msg_bag_refresh_failed";
            case REDRAW -> "msg_bag_redraw_failed";
        });
    }

    /** Records what the window shows now, and which screen of it is on view. */
    private void show(ItemStack[] contents, Set<Integer> damaged) {
        shownContents = padToContainer(contents);
        damagedSlots = damaged;
        effectiveCapacity = RemoteBagConfig.effectiveCapacity(configuredCapacity, contents);
        screen = Math.min(screen, (effectiveCapacity - 1) / slotsPerScreen);
    }

    /** Opened for editing and may not write: gives the page back and shows it read-only. */
    private void downgradeToReadOnly() {
        editRightsLost = true;
        releaseLock();
    }

    /** The container an editor writes: the page's items as its baseline, written through the claim service. */
    private ContainerSpec editableSpec(ItemStack[] contents) {
        return ContainerSpec.storage(RemoteBagConfig.MAX_ADDRESSABLE_SLOTS)
                .baseline(contentsAsList(contents))
                .disposition(Disposition.COMMIT)
                .policy(this::decide)
                .store(this::writePage)
                .commitTimeout(commitTimeout)
                .undelivered(this::oweUndelivered)
                .onChange(this::pageChanged)
                .build();
    }

    /** The container a viewer looks at: a copy of the page, bound read-only, discarded when the window closes. */
    private SlotContainer readOnlyContainer(ItemStack[] contents) {
        SlotContainer copy = ui.container(ContainerSpec.template(RemoteBagConfig.MAX_ADDRESSABLE_SLOTS)
                .baseline(contentsAsList(contents)).build());
        copy.setReadOnly(true);
        return copy;
    }

    /**
     * Items the framework reported as undelivered when it handed back what this page's container had been given:
     * 7.x returns those items on a later tick than the close, and by then the player may have quit, in which case
     * the framework delivers nothing; items that did not fit and whose drop another plugin cancelled are reported
     * here as well. They are owed to that player and given at their next join (through the claim
     * service, the same route a refused write's put-ins take); with no claim service running there is nowhere to
     * hold them, and the loss is logged.
     *
     * @param player the player the items belong to
     * @param items  what the framework could not deliver
     */
    private void oweUndelivered(java.util.UUID player, java.util.List<ItemStack> items) {
        BagEditClaimService claims = lockService.getClaimService();
        if (claims == null) {
            plugin.getLogger().warn("UltiRemoteBag: " + ItemReturns.describe(items) + " of bag page " + pageNum
                    + " of " + ownerUuid + " could not be delivered and no claim service is running to hold them:"
                    + " they are neither in the page nor with the player");
            return;
        }
        plugin.getLogger().warn(bagText.log("log_bag_items_owed", String.valueOf(player), String.valueOf(ownerUuid),
                String.valueOf(pageNum), ItemReturns.describe(items)));
        claims.oweUndelivered(player, ownerUuid, pageNum, items);
    }

    // ==================== The page's write ====================

    /**
     * The container's store. The stage it returns stays unfinished until the write has landed or has been proved
     * refused, so a retry keeps the container frozen instead of answering {@code Unknown} early, and the module --
     * never the framework -- decides what happens to the items.
     */
    private CompletionStage<StoreAnswer> writePage(ContainerSnapshot snapshot) {
        if (!isEditable()) {
            // A window that has lost its edit rights starts no write. A frozen or ended container never asks for one.
            return CompletableFuture.completedFuture(StoreAnswer.unknown(null));
        }
        ItemStack[] items = contentsFromArray(snapshot.contents());
        RemoteBagService.PageRead base = pageRead;
        // Encoded here, on the server thread: what is written is exactly what the container holds.
        String contents = bagService.encodePage(items, base);
        checkContributions(container.changes().putInBy());
        BagEditClaimService claims = lockService.getClaimService();
        CompletionStage<PageWrite> settled;
        if (claims == null) {
            activeWriteStatus = null;
            settled = writeWithoutClaim(items, contents, base);
        } else {
            BagEditClaimService.UiWrite submission = claims.submitUiWrite(
                    viewer.getUniqueId(), ownerUuid, pageNum, items, contents, base, claimToken);
            activeWriteStatus = submission.getStatus();
            settled = submission.getStage();
        }
        // The answer is applied on the container's own thread, which is what the framework does with a stage it is
        // given from its own store call. A write that landed is the page's new version: the window writes against
        // it from now on (the framework moves its own baseline on Written too), or the next change of a healthy
        // page would be conditioned on a version this server itself has already replaced.
        return settled.thenApply(outcome -> {
            if (outcome.written() && outcome.stored() != null) {
                pageRead = outcome.stored();
            }
            return storeAnswer(outcome);
        });
    }

    /** What the container is told about its write: stored, or not known to be stored (never a refund). */
    private static StoreAnswer storeAnswer(PageWrite settled) {
        return settled.written() ? StoreAnswer.written() : StoreAnswer.unknown(null);
    }

    /**
     * A server with no claims table: the plain conditional write 6.x did, off the server thread. A write that
     * throws is not known to have committed, and with no claim service nothing can retry it, so it is answered as
     * not stored -- which freezes the page rather than writing it twice.
     */
    private CompletionStage<PageWrite> writeWithoutClaim(ItemStack[] items, String contents,
                                                         RemoteBagService.PageRead base) {
        CompletableFuture<PageWrite> settled = new CompletableFuture<>();
        scheduler.async().execute(() -> {
            try {
                RemoteBagService.PageRead written = bagService.writePage(ownerUuid, pageNum, items, contents, base);
                settled.complete(new PageWrite(written != null, written));
            } catch (RuntimeException e) {
                plugin.getLogger().warn(e, bagText.log("log_bag_update_failed"));
                settled.complete(new PageWrite(false, null));
            }
        });
        return settled;
    }

    /**
     * The framework counts who put each item in. This module refunds from the page's own baseline instead
     * ({@link ItemReturns#putIn}), so a contribution attributed to somebody other than this viewer would mean the
     * container had taken in an item this window cannot account for.
     */
    private void checkContributions(Map<UUID, List<ItemStack>> putInBy) {
        for (Map.Entry<UUID, List<ItemStack>> contributor : putInBy.entrySet()) {
            if (!contributor.getKey().equals(viewer.getUniqueId()) && !contributor.getValue().isEmpty()) {
                plugin.getLogger().warn("UltiRemoteBag: bag page " + pageNum + " of " + ownerUuid
                        + " holds " + ItemReturns.describe(contributor.getValue()) + " attributed to "
                        + contributor.getKey() + ", while " + viewer.getName() + " is the only viewer of this page");
            }
        }
    }

    /**
     * The framework's notice that a transfer has been applied. The first change of a page is written in this
     * callback: the whole page is registered as one snapshot, so a gesture that moved several slots, or moved one
     * slot out and another in, is one write and not several.
     */
    private void pageChanged(ContainerChange change) {
        if (ended || !isEditable() || writeInFlight) {
            return;
        }
        writeInFlight = true;
        fallbackWriteId--;
        activeWriteStatus = null;
        try {
            CompletableFuture<CommitOutcome> commit = container.commit().toCompletableFuture();
            inFlightCommit = commit;
            commit.whenComplete(this::writeGateReleased);
        } catch (RuntimeException e) {
            // Reached when the scheduler refuses the commit's timeout task: the container is still editable then. The
            // gesture has already moved the items and the framework only logs a commit it cannot start, so the page
            // must not keep accepting edits: freeze it, and hand the frozen page to the same settlement.
            plugin.getLogger().warn(e, bagText.log("log_bag_update_failed"));
            inFlightCommit = null;
            writeInFlight = false;
            freezeAfterFailedCommit();
        }
    }

    /**
     * A {@code commit()} that threw before the framework took the write on: no answer will arrive, so the page is
     * frozen and its snapshot kept for the claim service to write, exactly as a write the database did not answer
     * was kept. Nothing is given back when the write can still land.
     */
    private void freezeAfterFailedCommit() {
        if (ended || isFrozenOrEnded() || isCommitting()) {
            return;
        }
        BagEditClaimService.WriteStatus status = activeWriteStatus;
        if (status != null) {
            applyCommitTroubleStatus(status);
            return;
        }
        BagEditClaimService claims = lockService.getClaimService();
        ItemStack[] items = containerContents();
        BagEditClaimService.WriteStatus keptStatus = (!isEditable() || claims == null || pageRead == null)
                ? null
                : claims.keepWindowWithStatus(viewer.getUniqueId(), ownerUuid, pageNum, items, pageRead, claimToken);
        if (keptStatus == null) {
            // Nothing can be kept: what was put in since the read goes back, as it did in 6.x.
            giveBackPutIns(items);
            rememberRefusal(viewer.getUniqueId(), ownerUuid, pageNum);
            if (isEditable()) {
                turnReadOnly("bag_claim_lost_read_only");
            }
            return;
        }
        activeWriteStatus = keptStatus;
        turnReadOnly("bag_storage_trouble_read_only");
        tryReportActiveOutcome(keptStatus, false);
    }

    /**
     * Test support: true while no commit of this window is still awaiting its write-gate release, and true
     * once the last one has been released. A test that wants the moment a change's write has been answered
     * polls this together with the claim service's kept-write record.
     */
    public boolean isWriteSettled() {
        return !writeInFlight;
    }

    /**
     * The container's answer, applied. {@code Written} moved the baseline; {@code Unknown} left the container
     * {@code FAILED} for good, which is how a page whose write cannot be settled stops accepting edits until it
     * is reopened on the page as stored.
     */
    private void writeGateReleased(CommitOutcome outcome, Throwable failure) {
        scheduler.global().execute(() -> {
            if (ended) {
                return;
            }
            inFlightCommit = null;
            writeInFlight = false;
            BagEditClaimService.WriteStatus status = activeWriteStatus;
            if (outcome == CommitOutcome.WRITTEN || outcome == CommitOutcome.UNCHANGED) {
                if (status != null) {
                    tryReportActiveOutcome(status, false);
                    if (isEditable() && !isFrozenOrEnded()
                            && status.getVerdict() != BagEditClaimService.WriteVerdict.PENDING) {
                        activeWriteStatus = null;
                    }
                }
                return;
            }
            if (status != null) {
                applyCommitTroubleStatus(status);
                return;
            }
            editRightsLost = true;
            reportFailureWriteId(fallbackWriteId);
            refreshFromStoredPage();
            markFrozenReadOnly();
        });
    }

    private void applyCommitTroubleStatus(BagEditClaimService.WriteStatus status) {
        switch (status.getVerdict()) {
            case PENDING -> {
                BagEditClaimService claims = lockService.getClaimService();
                if (claims != null) {
                    claims.deferPendingWriteState(ownerUuid, pageNum, claimToken);
                }
                status.markNeedsLandedNotice();
                if (isEditable()) {
                    turnReadOnly("bag_storage_trouble_read_only");
                }
                tryReportActiveOutcome(status, false);
            }
            case LANDED -> {
                status.markNeedsLandedNotice();
                markFrozenReadOnly();
                tryReportActiveOutcome(status, false);
            }
            case REFUSED, ABANDONED -> {
                editRightsLost = true;
                tryReportActiveOutcome(status, false);
                refreshFromStoredPage();
                markFrozenReadOnly();
            }
        }
    }

    /**
     * Whether a transfer may be applied to this page now. Nothing here touches storage: the page's authority is
     * judged from what this server already knows, and the write itself is fenced in the database.
     */
    private TransferDecision decide(TransferRequest request) {
        if (!isEditable()) {
            return TransferDecision.refuse(bagText.text("msg_readonly_no_move"));
        }
        if (writeInFlight) {
            return TransferDecision.refuse(bagText.text("message.saving_read_only"));
        }
        BagEditClaimService claims = lockService.getClaimService();
        if (claims != null && claims.editState(ownerUuid, pageNum, claimToken)
                != BagEditClaimService.EditState.EDITABLE) {
            return TransferDecision.refuse(bagText.text("msg_readonly_no_move"));
        }
        if (request.kind() == TransferKind.TAKE_OUT && !mayTakeOut()) {
            // Decided 2026-12-04: an item leaves the page for the player before the write that removes it from the
            // page, so taking out needs a claim this server has confirmed recently -- 6.x's rule: half the timeout
            // plus one renewal tick. Putting in never needs it: that write can only add.
            return TransferDecision.refuse(bagText.text("message.take_out_unconfirmed"));
        }
        if (!room.holds(contentsAfter(request), pageRead)) {
            return TransferDecision.refuse(bagText.text(request.kind() == TransferKind.PUT_IN
                    ? "message.page_too_large_put" : "message.page_too_large_take"));
        }
        return TransferDecision.allow();
    }

    /**
     * The page with one transfer applied. A shift-click or a drag asks about each slot with the earlier ones applied. A
     * swap asks about taking out and then about putting in, both before anything moved: the second answer is about the
     * page as the swap leaves it.
     */
    private ItemStack[] contentsAfter(TransferRequest request) {
        ItemStack[] items = containerContents();
        ItemStack there = items[request.index()];
        ItemStack moved = request.item();
        int amount = request.amount();
        if (request.kind() == TransferKind.TAKE_OUT) {
            amount = there == null ? 0 : there.getAmount() - amount;
        } else if (moved.isSimilar(there) && there.getAmount() + amount <= moved.getMaxStackSize()) {
            amount += there.getAmount();
        }
        items[request.index()] = amount > 0 ? moved.asQuantity(amount) : null;
        return items;
    }

    /** Whether this window's claim is confirmed enough to let items leave the page (memory only, no storage call). */
    private boolean mayTakeOut() {
        BagEditClaimService claims = lockService.getClaimService();
        return claims == null || claims.mayTakeOut(ownerUuid, pageNum, claimToken);
    }

    // ==================== The window's contents ====================

    /** The screen this window shows now: this screen's content slots, the toolbar row, and the unused slots filled. */
    private Grid grid() {
        Grid.Builder grid = Grid.builder(title(), rows);
        int first = screen * slotsPerScreen;
        int visible = visibleSlots();
        int toolbar = rows - 1;
        BindingMode mode = isEditable() ? BindingMode.EDITABLE : BindingMode.VIEW;
        for (int slot = 0; slot < visible; slot++) {
            int index = first + slot;
            if (damagedSlots.contains(index)) {
                setIcon(grid, GridSlot.ofIndex(slot), GridItem.of(ItemSpec.builder(Material.BARRIER)
                        .name(bagText.text("message.damaged_page")).build()));
            } else {
                grid.bind(GridSlot.ofIndex(slot), container, index, mode);
            }
        }
        for (int slot = visible; slot < slotsPerScreen; slot++) {
            setIcon(grid, GridSlot.ofIndex(slot), GridItem.of(glass(Material.GRAY_STAINED_GLASS_PANE)));
        }
        for (int column = 0; column < Grid.COLUMNS; column++) {
            if (column != BACK_COLUMN && column != PREVIOUS_COLUMN && column != REFRESH_COLUMN
                    && column != SAVE_COLUMN && column != MODE_COLUMN && column != NEXT_COLUMN
                    && column != CLOSE_COLUMN) {
                setIcon(grid, GridSlot.of(toolbar, column), GridItem.of(glass(Material.GRAY_STAINED_GLASS_PANE)));
            }
        }
        setIcon(grid, GridSlot.of(toolbar, BACK_COLUMN), GridItem.of(ItemSpec.builder(Material.YELLOW_STAINED_GLASS_PANE)
                .name(bagText.text("btn_back"))
                .lore(List.of(bagText.text("lore_back_to_main"))).build(), click -> backToMainPage()));
        setIcon(grid, GridSlot.of(toolbar, PREVIOUS_COLUMN), screenButton(-1));
        setIcon(grid, GridSlot.of(toolbar, NEXT_COLUMN), screenButton(1));
        setIcon(grid, GridSlot.of(toolbar, REFRESH_COLUMN), accessMode == AccessMode.READ_ONLY
                ? refreshButton() : GridItem.of(glass(Material.GRAY_STAINED_GLASS_PANE)));
        setIcon(grid, GridSlot.of(toolbar, SAVE_COLUMN), saveButton());
        setIcon(grid, GridSlot.of(toolbar, MODE_COLUMN), modeIndicator());
        setIcon(grid, GridSlot.of(toolbar, CLOSE_COLUMN), GridItem.of(ItemSpec.builder(Material.RED_STAINED_GLASS_PANE)
                .name(bagText.text("btn_close"))
                .lore(List.of(bagText.text("lore_close_save"))).build(), click -> closeButtonClicked()));
        return grid.build();
    }

    /** The screen's next or previous button, or nothing where that screen does not exist. */
    private GridItem screenButton(int direction) {
        int total = Math.max(1, (effectiveCapacity + slotsPerScreen - 1) / slotsPerScreen);
        int next = screen + direction;
        if (next < 0 || next * slotsPerScreen >= effectiveCapacity) {
            return GridItem.of(glass(Material.GRAY_STAINED_GLASS_PANE));
        }
        ItemSpec icon = ItemSpec.builder(Material.ARROW)
                .name(bagText.text(direction < 0 ? "btn_content_previous" : "btn_content_next"))
                .lore(List.of(bagText.text("lore_content_screen",
                        String.valueOf(screen + 1), String.valueOf(total)))).build();
        return GridItem.of(icon, click -> {
            if (next * slotsPerScreen >= effectiveCapacity) {
                return;
            }
            screen = next;
            session.update(grid());
        });
    }

    /** The read-only window's Refresh button. */
    private GridItem refreshButton() {
        ItemSpec icon = ItemSpec.builder(Material.SUNFLOWER)
                .name(bagText.text("btn_refresh"))
                .lore(List.of(bagText.text("lore_refresh_hint1"), bagText.text("lore_refresh_hint2"),
                        bagText.text("lore_refresh_hint3"))).build();
        return GridItem.of(icon, click -> refresh());
    }

    /** The editor's Save button; read-only windows get the disabled one, which says why it cannot save. */
    private GridItem saveButton() {
        if (!isEditable()) {
            ItemSpec disabled = ItemSpec.builder(Material.RED_STAINED_GLASS_PANE)
                    .name(bagText.text("btn_save_disabled"))
                    .lore(List.of(bagText.text("lore_readonly_hint1"), bagText.text("lore_readonly_hint2"),
                            bagText.text("lore_readonly_hint3"), bagText.text("lore_readonly_hint4"))).build();
            return GridItem.of(disabled, click -> {
                SoundUtil.playErrorSound(viewer, config);
                bagText.send(viewer, "msg_cannot_save_readonly");
            });
        }
        ItemSpec icon = ItemSpec.builder(Material.EMERALD)
                .name(bagText.text("btn_save"))
                .lore(List.of(bagText.text("lore_save_hint"))).build();
        return GridItem.of(icon, click -> saveButtonClicked());
    }

    /** The mode the page is in, as 6.x showed it: an edit window that lost its claim says read-only. */
    private GridItem modeIndicator() {
        if (isEditable()) {
            return GridItem.of(ItemSpec.builder(Material.LIME_STAINED_GLASS_PANE)
                    .name(bagText.text("mode_edit"))
                    .lore(List.of(bagText.text("lore_edit_mode"))).build());
        }
        return GridItem.of(ItemSpec.builder(Material.RED_STAINED_GLASS_PANE)
                .name(bagText.text("mode_readonly"))
                .lore(List.of(bagText.text("lore_readonly_mode1"), bagText.text("lore_readonly_mode2"))).build());
    }

    private static void setIcon(Grid.Builder grid, GridSlot slot, GridItem item) {
        grid.set(slot, item);
    }

    private static ItemSpec glass(Material colour) {
        return ItemSpec.builder(colour).name(Text.plain(" ")).build();
    }

    private Text title() {
        return accessMode == AccessMode.READ_ONLY || editRightsLost
                ? bagText.text("gui.title.bag_readonly", String.valueOf(pageNum))
                : bagText.text("bag_name", String.valueOf(pageNum));
    }

    /** Content slots on this screen that belong to the page, counting neither the toolbar row nor the empty tail. */
    private int visibleSlots() {
        return Math.min(slotsPerScreen, effectiveCapacity - screen * slotsPerScreen);
    }

    // ==================== Button actions ====================

    /** Back to the bag list. Closing this window writes and releases what it holds, as closing it by hand does. */
    private void backToMainPage() {
        SoundUtil.playPageSound(viewer, config);
        new RemoteBagMainGUI(viewer, plugin, bagService, lockService, config, ui, scheduler, bagText).open();
    }

    /** The read-only window's Refresh: show the page as stored now, and take edit mode if the page is free now. */
    private void refresh() {
        if (!readPage(Load.REFRESH)) {
            return;
        }
        if (lockService.isClaimedElsewhere(ownerUuid, pageNum)) {
            // Still being edited on another server: stay read-only, say why, and show the page as stored now.
            SoundUtil.playErrorSound(viewer, config);
            bagText.send(viewer, "bag_read_only_other_server");
            reloadContainer();
            return;
        }
        if (lockService.canUpgradeToEdit(ownerUuid, pageNum)) {
            bagText.send(viewer, "msg_upgrading_to_edit");
            settleClose();
            BagOpenResult result = viewer.getUniqueId().equals(ownerUuid)
                    ? lockService.ownerOpen(ownerUuid, pageNum, viewer)
                    : lockService.adminOpen(ownerUuid, pageNum, viewer);
            if (result.isReadOnlyMode()) {
                result.sendTo(bagText, viewer);
            }
            new RemoteBagContentGUI(viewer, plugin, ownerUuid, pageNum, bagService, lockService, config,
                    result.getAccessMode(), ui, scheduler, bagText).open();
            return;
        }
        SoundUtil.playErrorSound(viewer, config);
        bagText.send(viewer, "msg_owner_still_using");
        reloadContainer();
    }

    /** The editor's Save: report when the page's in-flight write settles (never blocking the server thread). */
    private void saveButtonClicked() {
        long writeId = fallbackWriteId;
        CompletableFuture<CommitOutcome> pending = inFlightCommit;
        BagEditClaimService claims = lockService.getClaimService();
        BagEditClaimService.WriteStatus status = activeWriteStatus;
        if (status != null) {
            saveRequestedWriteIds.add(status.getWriteId());
            if (status.getVerdict() != BagEditClaimService.WriteVerdict.PENDING) {
                SAVE_REQUESTED_WINDOWS.remove(status.getWriteId(), this);
                tryReportActiveOutcome(status, false);
                return;
            }
            SAVE_REQUESTED_WINDOWS.put(status.getWriteId(), this);
        }
        if (pending == null) {
            if (status != null) {
                reportPendingForToolbarSave(claims, true);
                return;
            }
            if (claims != null && claims.hasKeptWrite(ownerUuid, pageNum)) {
                reportPendingForToolbarSave(claims, true);
                return;
            }
            bagText.send(viewer, "message.nothing_to_save");
            return;
        }
        if (claims != null && claims.isSaveAwaitingRetry(ownerUuid, pageNum)) {
            reportPendingForToolbarSave(claims, true);
            return;
        }
        awaitStageWithin(pending, outcome -> outcome == CommitOutcome.WRITTEN || outcome == CommitOutcome.UNCHANGED
                ? AsyncWaitOutcome.WRITTEN : AsyncWaitOutcome.FAILED, state -> {
            if (!viewer.isOnline()) {
                if (status != null) {
                    SAVE_REQUESTED_WINDOWS.remove(status.getWriteId(), this);
                }
                return;
            }
            if (status != null) {
                if (status.getVerdict() == BagEditClaimService.WriteVerdict.PENDING) {
                    reportPendingForToolbarSave(claims, !ended);
                } else {
                    SAVE_REQUESTED_WINDOWS.remove(status.getWriteId(), this);
                    tryReportActiveOutcome(status, true);
                }
                return;
            }
            if (ended) {
                return;
            }
            if (state == AsyncWaitOutcome.WRITTEN) {
                if (reportedOutcomeWriteIds.add(writeId)) {
                    bagText.send(viewer, "msg_bag_saved");
                }
            } else if (state == AsyncWaitOutcome.TIMED_OUT) {
                bagText.send(viewer, "message.saving_read_only");
            } else {
                reportFailureWriteId(writeId);
            }
        });
    }

    private void reportPendingForToolbarSave(BagEditClaimService claims, boolean sendChat) {
        if (claims != null) {
            claims.noteSavePending(ownerUuid, pageNum);
        }
        if (sendChat) {
            bagText.send(viewer, "msg_save_pending");
        }
    }

    /**
     * Closes the window: settles it first, so this page's write and its lock are given up before whoever asks
     * next is told the page is free, and only then takes the screen away.
     */
    private void closeWindow() {
        settleClose();
        if (session != null && session.isOpen()) {
            session.close();
        }
    }

    private enum AsyncWaitOutcome { WRITTEN, TIMED_OUT, FAILED }

    /**
     * Observes a commit/end stage on the server thread without ever blocking it on {@code Future#get}, delivering
     * either the real completion outcome or a non-blocking {@link #WAIT_FOR_WRITE_MILLIS} timeout once.
     */
    private <T> void awaitStageWithin(CompletableFuture<T> stage, Function<T, AsyncWaitOutcome> classifier,
                                      Consumer<AsyncWaitOutcome> callback) {
        if (stage.isDone()) {
            callback.accept(completedOutcome(stage, classifier));
            return;
        }
        AtomicBoolean completed = new AtomicBoolean();
        TaskHandle[] timerRef = new TaskHandle[1];
        timerRef[0] = scheduler.global().runLater(Duration.ofMillis(WAIT_FOR_WRITE_MILLIS), () -> {
            if (completed.compareAndSet(false, true)) {
                callback.accept(AsyncWaitOutcome.TIMED_OUT);
            }
        });
        stage.whenComplete((value, failure) -> {
            Runnable deliver = () -> {
                if (completed.compareAndSet(false, true)) {
                    TaskHandle timer = timerRef[0];
                    if (timer != null) {
                        timer.cancel();
                    }
                    callback.accept(failure != null ? AsyncWaitOutcome.FAILED : classifier.apply(value));
                }
            };
            if (scheduler.global().isCurrentThread()) {
                deliver.run();
            } else {
                scheduler.global().execute(deliver);
            }
        });
    }

    private static <T> AsyncWaitOutcome completedOutcome(CompletableFuture<T> stage,
                                                         Function<T, AsyncWaitOutcome> classifier) {
        try {
            return classifier.apply(stage.join());
        } catch (CompletionException | CancellationException e) {
            return AsyncWaitOutcome.FAILED;
        }
    }

    /** Shows the page as stored now, so a window whose write was refused cannot keep showing its own version. */
    private void refreshFromStoredPage() {
        if (!readPage(Load.REDRAW)) {
            return;
        }
        reloadContainer();
    }

    /** Puts the page this window just read into its container and redraws the screen (server thread). */
    private void reloadContainer() {
        if (container == null || ended) {
            return;
        }
        try {
            if (container.state() == ContainerState.FAILED || container.state() == ContainerState.ENDED) {
                // A frozen container cannot be reloaded: the viewer reopens the page to see the stored one.
                return;
            }
            container.load(contentsAsList(shownContents));
        } catch (IllegalStateException e) {
            // COMMITTING: this window shows what it shows until the write settles, and settles again after.
            plugin.getLogger().warn(e, bagText.log("log_bag_update_failed"));
            return;
        }
        if (session != null && session.isOpen()) {
            session.update(grid());
        }
    }

    // ==================== Closing ====================

    /**
     * The UI service's result for this window: whatever ended it, the window is settled once. The close sound plays
     * only when the player closed the page, not when the module, another plugin, a quit or an unload ended it.
     */
    private void sessionSettled(UiResult<Ack> result, Throwable failure) {
        boolean closedByPlayer = !ended && result instanceof UiResult.Closed<Ack> closed
                && closed.reason() == CloseReason.PLAYER;
        settleClose();
        if (closedByPlayer) {
            SoundUtil.playCloseSound(viewer, config);
        }
    }

    /** The Close button: the player closes the page, but the UI service reports it as closed by code. */
    private void closeButtonClicked() {
        boolean open = !ended;
        closeWindow();
        if (open) {
            SoundUtil.playCloseSound(viewer, config);
        }
    }

    /**
     * Ends this window: writes what its container still holds through that container, releases its lock and its
     * own session's claim, and drops the read cache of a player who is not on this server. Idempotent.
     */
    private void settleClose() {
        settleClose(false);
    }

    private void settleClose(boolean disabling) {
        if (settled()) {
            return;
        }
        if (!org.bukkit.Bukkit.isPrimaryThread()) {
            // A container belongs to the server thread, and its answer must be applied there; a close reported
            // from anywhere else is ordered onto it rather than run against container state it may not touch.
            scheduler.global().execute(() -> settleCloseNow(disabling));
            return;
        }
        settleCloseNow(disabling);
    }

    private void settleCloseNow(boolean disabling) {
        OPEN.remove(viewer.getUniqueId(), this);
        try {
            if (container != null) {
                // The framework's own end-of-container commit runs the store for any change this page has not
                // written yet; a write already in flight is joined, not started again.
                awaitContainerEnd(container.end(), disabling);
            }
        } finally {
            releaseLock();
            bagService.forgetUnlessOnline(ownerUuid);
        }
    }

    /** Marks this window settled; true if it already was. */
    private synchronized boolean settled() {
        if (ended) {
            return true;
        }
        ended = true;
        return false;
    }

    /**
     * Ends a container without blocking the server thread on its {@code end()} stage (which completes only once
     * the container's commit finishes on the server thread itself). Unsettled writes remain kept by the claim
     * service and the viewer is notified once if settlement stays pending past {@link #WAIT_FOR_WRITE_MILLIS} or fails.
     */
    private void awaitContainerEnd(CompletionStage<EndOutcome> ending, boolean disabling) {
        if (ending == null) {
            return;
        }
        CompletableFuture<EndOutcome> future = ending.toCompletableFuture();
        BagEditClaimService.WriteStatus status = activeWriteStatus;
        if (future.isDone()) {
            logIfEndFailed(future);
            if (!disabling && status != null && status.getVerdict() != BagEditClaimService.WriteVerdict.PENDING) {
                SAVE_REQUESTED_WINDOWS.remove(status.getWriteId(), this);
                tryReportActiveOutcome(status, true);
            }
            return;
        }
        if (disabling) {
            logFutureFailureOnComplete(future);
            return;
        }
        if (status != null && status.getVerdict() != BagEditClaimService.WriteVerdict.PENDING) {
            SAVE_REQUESTED_WINDOWS.remove(status.getWriteId(), this);
            tryReportActiveOutcome(status, true);
            logFutureFailureOnComplete(future);
            return;
        }
        BagEditClaimService claims = lockService.getClaimService();
        if (claims != null && claims.isSaveAwaitingRetry(ownerUuid, pageNum)) {
            claims.noteSavePending(ownerUuid, pageNum);
            if (viewer.isOnline()) {
                bagText.send(viewer, "msg_save_pending");
            }
            logFutureFailureOnComplete(future);
            return;
        }
        awaitStageWithin(future, outcome -> outcome == EndOutcome.UNKNOWN_KEPT_BY_STORE
                || outcome == EndOutcome.REFUSED_RETURNED ? AsyncWaitOutcome.FAILED : AsyncWaitOutcome.WRITTEN,
                state -> {
            if (future.isDone() && future.isCompletedExceptionally()) {
                logIfEndFailed(future);
            }
            BagEditClaimService.WriteStatus currentStatus = status != null ? status : activeWriteStatus;
            if (currentStatus != null) {
                if (currentStatus.getVerdict() == BagEditClaimService.WriteVerdict.PENDING) {
                    if (claims != null) {
                        claims.noteSavePending(ownerUuid, pageNum);
                    }
                    if (viewer.isOnline()) {
                        bagText.send(viewer, "msg_save_pending");
                    }
                } else {
                    SAVE_REQUESTED_WINDOWS.remove(currentStatus.getWriteId(), this);
                    tryReportActiveOutcome(currentStatus, true);
                }
                return;
            }
            if (state == AsyncWaitOutcome.WRITTEN) {
                return;
            }
            if (state == AsyncWaitOutcome.FAILED && viewer.isOnline()) {
                reportFailureWriteId(fallbackWriteId);
            }
        });
    }

    private void logFutureFailureOnComplete(CompletableFuture<EndOutcome> future) {
        future.whenComplete((outcome, failure) -> {
            if (failure != null) {
                plugin.getLogger().warn(failure, bagText.log("log_bag_update_failed"));
            }
        });
    }

    private void logIfEndFailed(CompletableFuture<EndOutcome> future) {
        try {
            future.join();
        } catch (CompletionException e) {
            plugin.getLogger().warn(e.getCause(), bagText.log("log_bag_update_failed"));
        } catch (CancellationException ignored) {
            // Container ended abnormally; nothing left to log.
        }
    }

    /** Releases this window's lock, and with it its own session's edit claim (named by its token). */
    private void releaseLock() {
        if (claimToken == null) {
            lockService.release(ownerUuid, pageNum, viewer.getUniqueId());
        } else {
            lockService.release(ownerUuid, pageNum, viewer.getUniqueId(), claimToken);
        }
    }

    /** Whether this window may change its page: opened for editing, and not turned read-only since. */
    private boolean isEditable() {
        return accessMode == AccessMode.EDIT && !editRightsLost;
    }

    /** Stops this window writing anything more, and tells the viewer why. */
    private void turnReadOnly(String messageKey) {
        editRightsLost = true;
        SoundUtil.playErrorSound(viewer, config);
        bagText.send(viewer, messageKey);
        try {
            if (container != null && container.state() == ContainerState.EDITABLE) {
                container.setReadOnly(true);
            }
        } catch (IllegalStateException e) {
            // The framework refuses the change while it unloads the container, whose state still reads EDITABLE.
            plugin.getLogger().warn(e, bagText.log("log_bag_update_failed"));
        }
        if (session != null && session.isOpen()) {
            session.update(grid());
        }
    }

    /** Gives the viewer back every item the page holds beyond what it read (items taken out stay taken out). */
    private void giveBackPutIns(ItemStack[] items) {
        List<ItemStack> putIn = ItemReturns.putIn(pageRead == null ? null : pageRead.getItems(), items);
        if (!putIn.isEmpty()) {
            ItemReturns.giveBack(viewer, plugin.getLogger(), bagText, ownerUuid, pageNum, putIn);
        }
    }

    // ==================== Shared entry points ====================

    /**
     * Called on the server thread when the edit claim of {@code holderUuid}'s session on this page was lost: the
     * window that session has open stops writing, and says so. What it had put in goes back through the claim
     * service, which owns the snapshot of the write that was abandoned; items that had left the page stay with the
     * player, as they did in 6.x.
     */
    public static void claimLost(UUID holderUuid, UUID ownerUuid, int page, String token) {
        RemoteBagContentGUI window = openWindowOf(holderUuid, ownerUuid, page);
        if (window != null && window.isEditable() && window.holdsClaim(token)) {
            BagEditClaimService.WriteStatus interrupted = (window.writeInFlight || window.isCommitting())
                    ? window.activeWriteStatus
                    : null;
            window.turnReadOnly("bag_claim_lost_read_only");
            if (interrupted != null) {
                interrupted.markNeedsLandedNotice();
                window.tryReportActiveOutcome(interrupted, false);
            }
        }
    }

    /**
     * Called on the server thread when the claim could not be confirmed: the window stops writing at once and what
     * it shows is kept, to be written as soon as the claim is confirmed again; nothing is given back, because that
     * write can still land (UltiKits/UltiRemoteBag#54).
     */
    public static void claimTroubled(UUID holderUuid, UUID ownerUuid, int page, String token) {
        RemoteBagContentGUI window = openWindowOf(holderUuid, ownerUuid, page);
        if (window == null || !window.isEditable() || !window.holdsClaim(token)) {
            return;
        }
        if (window.isFrozenOrEnded()) {
            // A frozen (FAILED) or ENDED container holds display-only contents from an already-settled/failed write
            // (writeGateReleased may still be queued); never resurrect its snapshot into kept.
            BagEditClaimService.WriteStatus status = window.activeWriteStatus;
            if (status != null) {
                status.markNeedsLandedNotice();
            }
            window.markFrozenReadOnly();
            window.tryReportActiveOutcome(status, false);
            return;
        }
        BagEditClaimService claims = window.lockService.getClaimService();
        if (window.writeInFlight || window.isCommitting()) {
            if (claims == null) {
                window.turnReadOnly("bag_claim_lost_read_only");
                return;
            }
            BagEditClaimService.WriteStatus status = window.activeWriteStatus;
            switch (claims.deferPendingWriteState(ownerUuid, page, token)) {
                case KEPT, ALREADY_LANDED -> {
                    if (status != null) {
                        status.markNeedsLandedNotice();
                    }
                    window.turnReadOnly("bag_storage_trouble_read_only");
                    window.tryReportActiveOutcome(status, false);
                }
                case ALREADY_REFUSED -> {
                    window.markFrozenReadOnly();
                    window.tryReportActiveOutcome(status, false);
                }
                case CLAIM_LOST -> {
                    if (status != null) {
                        status.markNeedsLandedNotice();
                    }
                    window.turnReadOnly("bag_claim_lost_read_only");
                    window.tryReportActiveOutcome(status, false);
                }
            }
            return;
        }
        if (claims != null) {
            BagEditClaimService.WriteStatus keptStatus = window.pageRead == null ? null : claims.keepWindowWithStatus(
                    holderUuid, ownerUuid, page, window.containerContents(), window.pageRead, token);
            if (keptStatus == null) {
                window.turnReadOnly("bag_claim_lost_read_only");
                return;
            }
            window.activeWriteStatus = keptStatus;
        }
        window.turnReadOnly("bag_storage_trouble_read_only");
    }

    /**
     * Called on the server thread when a kept write of a page settled: notifies the matching session window of
     * its final outcome without altering frozen display contents, and refreshes any other open non-writing,
     * non-frozen read-only views (UltiKits/UltiRemoteBag#54).
     */
    public static void keptWriteSettled(UUID ownerUuid, int page) {
        keptWriteSettled(null, ownerUuid, page, null, null);
    }

    /**
     * Token-aware {@link #keptWriteSettled(UUID, int)} delivering the authoritative {@link BagEditClaimService.WriteStatus}
     * to a still-open window of the same session, even when that window froze after timeout.
     */
    public static void keptWriteSettled(UUID holderUuid, UUID ownerUuid, int page, String token,
                                        BagEditClaimService.WriteStatus status) {
        if (status != null) {
            if (status.getVerdict() == BagEditClaimService.WriteVerdict.LANDED) {
                forgetRefusal(holderUuid, ownerUuid, page);
            } else if (status.isResolved()) {
                // Recorded here as well as by the window: a window closed meanwhile no longer reports.
                rememberRefusal(holderUuid, ownerUuid, page);
            }
            RemoteBagContentGUI saveRequested = SAVE_REQUESTED_WINDOWS.remove(status.getWriteId());
            if (saveRequested != null) {
                saveRequested.onKeptWriteSettledForSaveRequest(status);
            }
        }
        for (RemoteBagContentGUI window : OPEN.values()) {
            if (window.ended || window.pageNum != page || !ownerUuid.equals(window.ownerUuid)) {
                continue;
            }
            if (status != null && window.holdsClaim(token)
                    && (holderUuid == null || holderUuid.equals(window.viewer.getUniqueId()))) {
                window.onKeptWriteSettledForOwnWindow(status);
            }
            BagEditClaimService claims = window.lockService.getClaimService();
            if (!window.isEditable() && !window.writeInFlight && !window.isFrozenOrEnded()
                    && (claims == null || !claims.holdsUnsettledWrite(ownerUuid, page, window.claimToken))) {
                try {
                    window.refreshFromStoredPage();
                } catch (RuntimeException e) {
                    // A view that cannot be redrawn now is redrawn by its Refresh button.
                    window.plugin.getLogger().warn(e, window.bagText.log("log_bag_update_failed"));
                }
            }
        }
    }

    private void onKeptWriteSettledForSaveRequest(BagEditClaimService.WriteStatus status) {
        if (status == null || !viewer.isOnline()) {
            return;
        }
        tryReportActiveOutcome(status, true);
    }

    private void onKeptWriteSettledForOwnWindow(BagEditClaimService.WriteStatus status) {
        if (ended || status == null) {
            return;
        }
        tryReportActiveOutcome(status, false);
    }

    private boolean shouldNotifyLanded(BagEditClaimService.WriteStatus status) {
        return !isEditable()
                || isFrozenFailed()
                || status.needsLandedNotice()
                || saveRequestedWriteIds.contains(status.getWriteId());
    }

    private void tryReportActiveOutcome(BagEditClaimService.WriteStatus status, boolean allowWhenEnded) {
        if (status == null || !viewer.isOnline() || (!allowWhenEnded && ended)) {
            return;
        }
        BagEditClaimService.WriteVerdict verdict = status.getVerdict();
        if (verdict == BagEditClaimService.WriteVerdict.PENDING) {
            return;
        }
        long writeId = status.getWriteId();
        if (verdict == BagEditClaimService.WriteVerdict.LANDED) {
            if (!shouldNotifyLanded(status)) {
                return;
            }
            if (!reportedOutcomeWriteIds.add(writeId)) {
                return;
            }
            bagText.send(viewer, "msg_bag_saved");
            return;
        }
        reportFailureWriteId(writeId);
    }

    private void reportFailureWriteId(long writeId) {
        if (!viewer.isOnline() || !firstFailureReport(writeId)) {
            return;
        }
        SoundUtil.playErrorSound(viewer, config);
        bagText.send(viewer, "msg_save_failed");
    }

    /** Whether this write's failure is still to be told; {@code /bag save} remembers it either way. */
    private boolean firstFailureReport(long writeId) {
        if (!reportedOutcomeWriteIds.add(writeId)) {
            return false;
        }
        rememberRefusal(viewer.getUniqueId(), ownerUuid, pageNum);
        return true;
    }

    /** Remembers that {@code holder}'s last change to a page of their own bag is not stored, while they are online. */
    private static void rememberRefusal(UUID holder, UUID owner, int page) {
        if (holder != null && holder.equals(owner) && org.bukkit.Bukkit.getPlayer(holder) != null) {
            REFUSED_PAGES.computeIfAbsent(holder, key -> new ConcurrentSkipListSet<>()).add(page);
        }
    }

    private static void forgetRefusal(UUID holder, UUID owner, int page) {
        if (holder != null && holder.equals(owner)) {
            REFUSED_PAGES.computeIfPresent(holder, (key, pages) -> {
                pages.remove(page);
                return pages.isEmpty() ? null : pages;
            });
        }
    }

    /**
     * The pages of {@code player}'s own bag whose last change was refused, in order, until they open them again. A
     * refused change is not stored, so {@code /bag save} must not answer that the bag is saved.
     */
    public static List<Integer> refusedPages(UUID player) {
        return List.copyOf(REFUSED_PAGES.getOrDefault(player, Set.of()));
    }

    /**
     * Whether {@code holderUuid} is, right now, looking at this bag page. This is what {@link BagLockService} asks
     * before letting a lock's timeout reclaim it: a holder who is online with the page open has not ended their
     * session. Presence is read from this registry and the open session, never kept in a flag, so a window that
     * stopped being open for any reason -- quit, death, another plugin's close, a replaced session -- cannot leave
     * a lock immortal.
     */
    public static boolean isPageOpenBy(UUID ownerUuid, int pageNum, UUID holderUuid) {
        if (ownerUuid == null || holderUuid == null) {
            return false;
        }
        RemoteBagContentGUI window = OPEN.get(holderUuid);
        return window != null && !window.ended && window.pageNum == pageNum && ownerUuid.equals(window.ownerUuid)
                && window.session != null && window.session.isOpen();
    }

    /**
     * Closes this player's open content window before another page is decided for them, so the page it holds is
     * written and its lock released before the new page's lock is arbitracted (UltiKits/UltiRemoteBag#41). The UI
     * service would close it when the new window opens, but only after the new page had been decided.
     */
    public static void closeOpenWindow(Player viewer) {
        if (viewer == null) {
            return;
        }
        RemoteBagContentGUI window = OPEN.get(viewer.getUniqueId());
        if (window != null) {
            window.closeWindow();
        }
    }

    /** What {@link #flushOpenEditPage} did; answers never block the main thread. */
    public enum FlushOutcome {
        /** No flushable page was open; nothing was written (nothing is ever written from the cache). */
        NO_OPEN_PAGE,
        /**
         * The open page's write landed, or the page held nothing the database did not already have.
         * Every change of an edit page is written as it is made, so a page with no commit in flight
         * has nothing unsaved; a write that did not land is kept by the claim service, and
         * {@code BagLockService#hasSavePending} is that question.
         */
        WRITTEN,
        /** The open page did not finish storing yet and remains kept in the claim service. */
        NOT_WRITTEN,
        /** The write failed/refused without staying kept while the window had already ended. */
        FAILED,
        /** The write failed/refused without staying kept and the open window already reported failure. */
        FAILED_REPORTED_BY_WINDOW
    }

    /**
     * Observes the write of the edit page {@code viewer} has open without blocking the server thread, so
     * {@code /bag save} can answer truthfully when the outcome arrives (or after {@link #WAIT_FOR_WRITE_MILLIS} if
     * still pending). Never starts a write of its own: every change was written when it was made.
     *
     * <p>The page must also be a page of the sender's OWN bag: an administrator looking at somebody else's bag
     * through {@code /bag see} holds a page whose viewer is the admin and whose owner is the target, and writing it
     * from this command would write the target's data on a command about the sender. A read-only page is skipped
     * for the same reason: writing a stale view back would overwrite the owner's page.
     */
    public static void flushOpenEditPage(Player viewer, Consumer<FlushOutcome> callback) {
        if (viewer == null) {
            callback.accept(FlushOutcome.NO_OPEN_PAGE);
            return;
        }
        RemoteBagContentGUI window = OPEN.get(viewer.getUniqueId());
        if (window == null || !window.isEditable() || !viewer.getUniqueId().equals(window.ownerUuid)) {
            callback.accept(FlushOutcome.NO_OPEN_PAGE);
            return;
        }
        // 7.x writes every change as it is made: with no commit of this page in flight there is nothing
        // left unsaved -- a write that did not land is kept by the claim service, which the caller asks
        // about separately (hasSavePending) -- so the page counts as written, and the command can answer
        // the clean-page case as decided ("no changes / already saved", design of 2026-12-05).
        long writeId = window.fallbackWriteId;
        CompletableFuture<CommitOutcome> pending = window.inFlightCommit;
        BagEditClaimService.WriteStatus status = window.activeWriteStatus;
        BagEditClaimService claims = window.lockService.getClaimService();
        if (status != null) {
            FlushOutcome decided = commandOutcomeOf(window, status, claims, pending == null);
            if (decided != null) {
                callback.accept(decided);
                return;
            }
        } else if (pending == null) {
            callback.accept(FlushOutcome.WRITTEN);
            return;
        }
        window.awaitStageWithin(pending, outcome -> outcome == CommitOutcome.WRITTEN || outcome == CommitOutcome.UNCHANGED
                ? AsyncWaitOutcome.WRITTEN : AsyncWaitOutcome.FAILED, state -> {
            if (status != null) {
                callback.accept(commandOutcomeOf(window, status, claims, true));
                return;
            }
            // No WriteStatus: claimService == null (writeWithoutClaim).
            if (state == AsyncWaitOutcome.WRITTEN) {
                callback.accept(FlushOutcome.WRITTEN);
            } else if (state == AsyncWaitOutcome.TIMED_OUT) {
                callback.accept(FlushOutcome.NOT_WRITTEN);
            } else {
                boolean shouldSend = window.firstFailureReport(writeId);
                callback.accept(shouldSend ? FlushOutcome.FAILED : FlushOutcome.FAILED_REPORTED_BY_WINDOW);
            }
        });
    }

    /**
     * Resolves {@code /bag save} outcome from the authoritative {@link BagEditClaimService.WriteStatus}:
     * success replies ({@link FlushOutcome#WRITTEN}) remain independent per requester, while failures
     * ({@link FlushOutcome#FAILED} / {@link FlushOutcome#FAILED_REPORTED_BY_WINDOW}) share the window's
     * per-{@code writeId} once-only notification record ({@link #reportedOutcomeWriteIds}, per FEATURES.md).
     */
    private static FlushOutcome commandOutcomeOf(RemoteBagContentGUI window, BagEditClaimService.WriteStatus status,
                                                BagEditClaimService claims, boolean treatPendingAsNotWritten) {
        return switch (status.getVerdict()) {
            case LANDED -> FlushOutcome.WRITTEN;
            case REFUSED, ABANDONED -> window.firstFailureReport(status.getWriteId())
                    ? FlushOutcome.FAILED
                    : FlushOutcome.FAILED_REPORTED_BY_WINDOW;
            case PENDING -> {
                if (treatPendingAsNotWritten
                        || (claims != null && claims.isSaveAwaitingRetry(window.ownerUuid, window.pageNum))) {
                    if (claims != null) {
                        claims.noteSavePending(window.ownerUuid, window.pageNum);
                    }
                    yield FlushOutcome.NOT_WRITTEN;
                }
                yield null;
            }
        };
    }

    /**
     * Saves the edit page {@code viewer} still has open, whoever's bag it is, before their quit releases its lock.
     * The UI service ends the window when the player disconnects, so this normally finds nothing; it exists so the
     * quit listener does not depend on that order.
     */
    public static void saveOpenEditPageOnQuit(Player viewer) {
        if (viewer == null) {
            return;
        }
        SAVE_REQUESTED_WINDOWS.entrySet()
                .removeIf(entry -> viewer.getUniqueId().equals(entry.getValue().viewer.getUniqueId()));
        RemoteBagContentGUI window = OPEN.get(viewer.getUniqueId());
        if (window != null) {
            window.settleClose();
        }
        REFUSED_PAGES.remove(viewer.getUniqueId());
    }

    /**
     * Module disable: every window still open stops, and its page is settled through its own container; the claim
     * service then writes every kept write for a bounded time and releases the claims this server holds
     * (UltiKits/UltiRemoteBag#54, gate 1 F3). The framework's own unload has usually ended these windows already;
     * this is what is left when it has not.
     */
    public static void keepOpenEditWindowsForDisable() {
        SAVE_REQUESTED_WINDOWS.clear();
        for (RemoteBagContentGUI window : List.copyOf(OPEN.values())) {
            window.settleClose(true);
        }
        REFUSED_PAGES.clear();
    }

    /** The open window of {@code holderUuid} on this page, or {@code null}. */
    private static RemoteBagContentGUI openWindowOf(UUID holderUuid, UUID ownerUuid, int page) {
        RemoteBagContentGUI window = holderUuid == null ? null : OPEN.get(holderUuid);
        if (window == null || window.ended || window.pageNum != page || !ownerUuid.equals(window.ownerUuid)) {
            return null;
        }
        return window;
    }

    /** Whether this window's session holds the claim with {@code token}. */
    private boolean holdsClaim(String token) {
        return token != null && token.equals(claimToken);
    }

    private void markFrozenReadOnly() {
        editRightsLost = true;
        if (session != null && session.isOpen()) {
            session.update(grid());
        }
    }

    private boolean isCommitting() {
        return container != null && container.state() == ContainerState.COMMITTING;
    }

    private boolean isFrozenFailed() {
        return container != null && container.state() == ContainerState.FAILED;
    }

    private boolean isFrozenOrEnded() {
        if (container == null) {
            return true;
        }
        ContainerState state = container.state();
        return state == ContainerState.FAILED || state == ContainerState.ENDED;
    }

    /** Both callers have ruled out a missing, committing, frozen or ended container on this thread. */
    private ItemStack[] containerContents() {
        return contentsFromArray(container.contents());
    }

    // ==================== Page shape ====================

    /** The page as a container-sized list, with empty stacks where the page holds nothing. */
    private static List<ItemStack> contentsAsList(ItemStack[] contents) {
        List<ItemStack> list = new ArrayList<>(RemoteBagConfig.MAX_ADDRESSABLE_SLOTS);
        for (ItemStack item : padToContainer(contents)) {
            list.add(item == null ? ItemStack.empty() : item);
        }
        return list;
    }

    /** The page as an array of container size, normalizing empty/AIR stacks to {@code null}. */
    private static ItemStack[] contentsFromArray(List<ItemStack> contents) {
        ItemStack[] result = padToContainer(contents.toArray(new ItemStack[0]));
        for (int index = 0; index < result.length; index++) {
            ItemStack item = result[index];
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
                result[index] = null;
            }
        }
        return result;
    }

    /** {@code contents} as an array of exactly the container's size, {@code null}s and all. */
    private static ItemStack[] padToContainer(ItemStack[] contents) {
        ItemStack[] padded = new ItemStack[RemoteBagConfig.MAX_ADDRESSABLE_SLOTS];
        if (contents != null) {
            for (int index = 0; index < Math.min(contents.length, padded.length); index++) {
                padded[index] = contents[index];
            }
        }
        return padded;
    }
}
