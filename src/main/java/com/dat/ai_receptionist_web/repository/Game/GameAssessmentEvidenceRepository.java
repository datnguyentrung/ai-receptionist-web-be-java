package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameAssessmentEvidence;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;
public interface GameAssessmentEvidenceRepository extends JpaRepository<GameAssessmentEvidence, UUID> {
    List<GameAssessmentEvidence> findByTenantIdAndStudentIdOrderByMeasuredAtDesc(UUID tenantId, UUID studentId);
}
