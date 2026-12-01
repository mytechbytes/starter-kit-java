package com.mytechbytes.starterkit.users.entity;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "user_profiles")
public class UserProfile {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    private String designation;

    private String company;

    @Column(nullable = false)
    private String timezone;

    @Column(nullable = false)
    private String language;

    private String country;

    private String address;

    private String city;

    private String postcode;

    @Column(name = "date_of_birth")
    private LocalDate dateOfBirth;

    /** The values of the installation's own fields, by key. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "custom_fields", nullable = false)
    private Map<String, String> customFields = new LinkedHashMap<>();

    @Column(name = "avatar_file_id")
    private UUID avatarFileId;

    protected UserProfile() {
    }

    public UserProfile(UUID userId, String timezone, String language) {
        this.userId = userId;
        this.timezone = timezone;
        this.language = language;
    }

    public void names(String first, String last, String display, String job, String companyName, String countryCode) {
        this.firstName = first;
        this.lastName = last;
        this.displayName = display;
        this.designation = job;
        this.company = companyName;
        this.country = countryCode;
    }

    public void rename(String display) {
        this.displayName = display;
    }

    public void details(String zone, String reads, String street, String town, String code, LocalDate born,
            Map<String, String> custom) {
        this.timezone = zone;
        this.language = reads;
        this.address = street;
        this.city = town;
        this.postcode = code;
        this.dateOfBirth = born;
        this.customFields = new LinkedHashMap<>(custom);
    }

    public void language(String reads) {
        this.language = reads;
    }

    public void avatar(UUID file) {
        this.avatarFileId = file;
    }

    /** Removes what says who the person was. */
    public void erase() {
        names("", "", "Deleted user", null, null, null);
        details("UTC", "en", null, null, null, null, Map.of());
        avatarFileId = null;
    }

    public UUID userId() {
        return userId;
    }

    public String company() {
        return company;
    }

    public String country() {
        return country;
    }

    public String address() {
        return address;
    }

    public String city() {
        return city;
    }

    public String postcode() {
        return postcode;
    }

    public LocalDate dateOfBirth() {
        return dateOfBirth;
    }

    public Map<String, String> customFields() {
        return customFields == null ? Map.of() : customFields;
    }

    public String firstName() {
        return firstName;
    }

    public String lastName() {
        return lastName;
    }

    public String displayName() {
        return displayName;
    }

    public String designation() {
        return designation;
    }

    public String timezone() {
        return timezone;
    }

    public String language() {
        return language;
    }

    public UUID avatarFileId() {
        return avatarFileId;
    }
}
