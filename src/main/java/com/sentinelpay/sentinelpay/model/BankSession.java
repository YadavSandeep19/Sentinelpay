package com.sentinelpay.sentinelpay.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "bank_session")
public class BankSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long userId;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private int eventCount;

    // label (synthetic ground truth)
    private boolean anomalous;
    private String scenario;
    private String campaignId;

    // authentication features
    private int failedAttempts;
    // device features
    private boolean newDevice;
    private boolean newRegion;
    // behavioural features
    private boolean beneficiaryAdded;
    private int actionCount;
    // temporal features
    private int loginHourDeviation;
    private double hoursSincePrevSession;
    // transactional features
    private int transferCount;
    private double maxTransferRatio;

    // output
    private double riskScore;
    private String riskLevel;
    private String topCategory;
    private String detectorVotes;   // detectors that raised an alert, comma separated

    public BankSession() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
    public int getEventCount() { return eventCount; }
    public void setEventCount(int eventCount) { this.eventCount = eventCount; }
    public boolean isAnomalous() { return anomalous; }
    public void setAnomalous(boolean anomalous) { this.anomalous = anomalous; }
    public String getScenario() { return scenario; }
    public void setScenario(String scenario) { this.scenario = scenario; }
    public String getCampaignId() { return campaignId; }
    public void setCampaignId(String campaignId) { this.campaignId = campaignId; }
    public int getFailedAttempts() { return failedAttempts; }
    public void setFailedAttempts(int failedAttempts) { this.failedAttempts = failedAttempts; }
    public boolean isNewDevice() { return newDevice; }
    public void setNewDevice(boolean newDevice) { this.newDevice = newDevice; }
    public boolean isNewRegion() { return newRegion; }
    public void setNewRegion(boolean newRegion) { this.newRegion = newRegion; }
    public boolean isBeneficiaryAdded() { return beneficiaryAdded; }
    public void setBeneficiaryAdded(boolean beneficiaryAdded) { this.beneficiaryAdded = beneficiaryAdded; }
    public int getActionCount() { return actionCount; }
    public void setActionCount(int actionCount) { this.actionCount = actionCount; }
    public int getLoginHourDeviation() { return loginHourDeviation; }
    public void setLoginHourDeviation(int loginHourDeviation) { this.loginHourDeviation = loginHourDeviation; }
    public double getHoursSincePrevSession() { return hoursSincePrevSession; }
    public void setHoursSincePrevSession(double hoursSincePrevSession) { this.hoursSincePrevSession = hoursSincePrevSession; }
    public int getTransferCount() { return transferCount; }
    public void setTransferCount(int transferCount) { this.transferCount = transferCount; }
    public double getMaxTransferRatio() { return maxTransferRatio; }
    public void setMaxTransferRatio(double maxTransferRatio) { this.maxTransferRatio = maxTransferRatio; }
    public double getRiskScore() { return riskScore; }
    public void setRiskScore(double riskScore) { this.riskScore = riskScore; }
    public String getRiskLevel() { return riskLevel; }
    public void setRiskLevel(String riskLevel) { this.riskLevel = riskLevel; }
    public String getTopCategory() { return topCategory; }
    public void setTopCategory(String topCategory) { this.topCategory = topCategory; }
    public String getDetectorVotes() { return detectorVotes; }
    public void setDetectorVotes(String detectorVotes) { this.detectorVotes = detectorVotes; }
}