package com.vault.wallet;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    Optional<Wallet> findByOwnerId(Long userId);

    /** Just the id, without loading the row (so a later locking read returns fresh data). */
    @Query("select w.id from Wallet w where w.owner.id = :userId")
    Optional<Long> findIdByOwnerId(Long userId);

    @Query("select w.id from Wallet w where w.kind = com.vault.wallet.Wallet.Kind.SYSTEM")
    Long findSystemWalletId();

    /**
     * SELECT ... FOR UPDATE: locks the rows until the transaction ends, so no other
     * payment can read or change these balances in between. Always locks in id order:
     * if A-to-B and B-to-A ran at the same time and each locked its own sender first,
     * each would wait for the other forever (a deadlock). One global order prevents that.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.id in :ids order by w.id")
    List<Wallet> lockAllInIdOrder(Collection<Long> ids);
}
