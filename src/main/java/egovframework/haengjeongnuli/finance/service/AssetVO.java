package egovframework.haengjeongnuli.finance.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 물품대장 한 줄: 취득한 물품의 위치·사용자·상태와 재물조사·처분 기록 */
public class AssetVO {

    /** 쓰는 중 */
    public static final String USE = "USE";
    /** 불용 (쓰지 않음, 처분 대기) */
    public static final String IDLE = "IDLE";
    public static final String DISPOSED = "DISPOSED";
    /** 처분 방법 (공유재산 및 물품 관리법: 관리전환·매각·양여·폐기) */
    public static final List<String> DISPOSE_METHODS = List.of("폐기", "매각", "양여", "관리전환");

    /** 불용을 결정한 전자결재 문서 */
    private Long idleDocId;
    private String disposeMethod;
    public Long getIdleDocId() { return idleDocId; }
    public void setIdleDocId(Long idleDocId) { this.idleDocId = idleDocId; }
    public String getDisposeMethod() { return disposeMethod; }
    public void setDisposeMethod(String disposeMethod) { this.disposeMethod = disposeMethod; }

    private String category;
    private String unit;
    private String noteType;
    private String note;
    private String isbn;
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getUnit() { return unit == null ? "개" : unit; }
    public void setUnit(String unit) { this.unit = unit; }
    public String getNoteType() { return noteType; }
    public void setNoteType(String noteType) { this.noteType = noteType; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getIsbn() { return isbn; }
    public void setIsbn(String isbn) { this.isbn = isbn; }
    public String getIsbnPretty() { return AssetStandard.isbnPretty(isbn); }
    /** 비고 한 줄: "수리 중 (○○서비스센터)" */
    public String getNoteLabel() {
        String t = noteType == null || "없음".equals(noteType) ? "" : noteType;
        if (note != null && !note.isBlank()) {
            t = t.isEmpty() ? note : t + " (" + note + ")";
        }
        return t;
    }

    private Long assetId;
    private String assetNo;
    private String name;
    private String spec;
    private int quantity;
    private long unitPrice;
    private LocalDate acquiredDate;
    private Long purchaseId;
    private String deptName;
    private String location;
    private String userName;
    private String status;
    private LocalDate lastCheckedAt;
    private String lastCheckedBy;
    private LocalDate disposedAt;
    private String disposeReason;
    private String createdBy;
    private LocalDateTime createdAt;
    private String purNo;

    public String getStatusLabel() {
        return switch (status == null ? "" : status) {
            case USE -> "사용";
            case IDLE -> "불용";
            case DISPOSED -> "처분";
            default -> "";
        };
    }

    public long getTotal() { return unitPrice * quantity; }

    public Long getAssetId() { return assetId; }
    public void setAssetId(Long assetId) { this.assetId = assetId; }
    public String getAssetNo() { return assetNo; }
    public void setAssetNo(String assetNo) { this.assetNo = assetNo; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSpec() { return spec; }
    public void setSpec(String spec) { this.spec = spec; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public long getUnitPrice() { return unitPrice; }
    public void setUnitPrice(long unitPrice) { this.unitPrice = unitPrice; }
    public LocalDate getAcquiredDate() { return acquiredDate; }
    public void setAcquiredDate(LocalDate acquiredDate) { this.acquiredDate = acquiredDate; }
    public Long getPurchaseId() { return purchaseId; }
    public void setPurchaseId(Long purchaseId) { this.purchaseId = purchaseId; }
    public String getDeptName() { return deptName; }
    public void setDeptName(String deptName) { this.deptName = deptName; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public LocalDate getLastCheckedAt() { return lastCheckedAt; }
    public void setLastCheckedAt(LocalDate lastCheckedAt) { this.lastCheckedAt = lastCheckedAt; }
    public String getLastCheckedBy() { return lastCheckedBy; }
    public void setLastCheckedBy(String lastCheckedBy) { this.lastCheckedBy = lastCheckedBy; }
    public LocalDate getDisposedAt() { return disposedAt; }
    public void setDisposedAt(LocalDate disposedAt) { this.disposedAt = disposedAt; }
    public String getDisposeReason() { return disposeReason; }
    public void setDisposeReason(String disposeReason) { this.disposeReason = disposeReason; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getPurNo() { return purNo; }
    public void setPurNo(String purNo) { this.purNo = purNo; }
}
