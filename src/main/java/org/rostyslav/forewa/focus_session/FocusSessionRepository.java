package org.rostyslav.forewa.focus_session;

import org.rostyslav.forewa.auth.UserAccount.UserAccount;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface FocusSessionRepository extends CrudRepository<FocusSession, UUID> {

    Optional<FocusSession> findByUserAndStatus(UserAccount user, FocusSessionStatus focusSessionStatus);
}
