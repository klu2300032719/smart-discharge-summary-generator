package com.example.discharge.ledger.repository;

import com.example.discharge.ledger.domain.*;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface DocumentPageRepository extends JpaRepository<DocumentPage, String> {
    List<DocumentPage> findByDocumentIdOrderByPageNoAsc(String documentId);
    Optional<DocumentPage> findByDocumentIdAndPageNo(String documentId, int pageNo);
}
