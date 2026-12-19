package studybooks.audit;

import org.springframework.stereotype.Service;

/** Nhat ky thay doi trang thai (SRS NFR-LOG-01): moi chuyen trang thai ghi actor va thoi diem. */
@Service
public class AuditService {

    private final AuditLogRepository logs;

    public AuditService(AuditLogRepository logs) {
        this.logs = logs;
    }

    public void record(String entityType, Long entityId, String fromStatus, String toStatus, Long actorId, String reason) {
        logs.save(new AuditLog(entityType, entityId, fromStatus, toStatus, actorId, reason));
    }
}
