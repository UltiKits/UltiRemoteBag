package com.ultikits.plugins.remotebag.entity;

import com.ultikits.ultitools.abstracts.data.BaseDataEntity;
import com.ultikits.ultitools.annotations.Column;
import com.ultikits.ultitools.annotations.Table;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** One confirmed return to the editing player, independent of page claims and save receipts. */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("remote_bag_refunds")
public class RemoteBagRefund extends BaseDataEntity<String> {
    @Column("holder_uuid")
    private String holderUuid;
    @Column("owner_uuid")
    private String ownerUuid;
    @Column("page_number")
    private int pageNumber;
    @Column(value = "contents", type = "LONGTEXT")
    private String contents;
    @Column("delivery")
    private String delivery;
}
