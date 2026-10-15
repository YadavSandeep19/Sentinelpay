package com.sentinelpay.sentinelpay.model;

import jakarta.persistence.*;

@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String homeRegion;
    private int usualLoginHour;
    private double avgTransferAmount;
    private double accountBalance;

    @Column(length = 500)
    private String knownDevices;

    @Column(length = 500)
    private String regularBeneficiaries;

    public AppUser() {}

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getHomeRegion() { return homeRegion; }
    public void setHomeRegion(String homeRegion) { this.homeRegion = homeRegion; }
    public int getUsualLoginHour() { return usualLoginHour; }
    public void setUsualLoginHour(int usualLoginHour) { this.usualLoginHour = usualLoginHour; }
    public double getAvgTransferAmount() { return avgTransferAmount; }
    public void setAvgTransferAmount(double avgTransferAmount) { this.avgTransferAmount = avgTransferAmount; }
    public double getAccountBalance() { return accountBalance; }
    public void setAccountBalance(double accountBalance) { this.accountBalance = accountBalance; }
    public String getKnownDevices() { return knownDevices; }
    public void setKnownDevices(String knownDevices) { this.knownDevices = knownDevices; }
    public String getRegularBeneficiaries() { return regularBeneficiaries; }
    public void setRegularBeneficiaries(String regularBeneficiaries) { this.regularBeneficiaries = regularBeneficiaries; }
}