package com.auction.complaint.repository;

import com.auction.complaint.entity.Complaint;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ComplaintRepository extends JpaRepository<Complaint, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Complaint c WHERE c.id = :id")
    Optional<Complaint> findByIdForUpdate(@Param("id") Long id);
    List<Complaint> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<Complaint> findByComplainantIdOrderByCreatedAtDesc(Long complainantId);
    List<Complaint> findByStatusOrderByCreatedAtDesc(String status);
}

