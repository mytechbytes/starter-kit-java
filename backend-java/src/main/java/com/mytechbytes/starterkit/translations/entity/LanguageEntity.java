package com.mytechbytes.starterkit.translations.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A language the application can be offered in. */
@Entity
@Table(name = "languages")
public class LanguageEntity {

    @Id
    private String code;

    @Column(nullable = false)
    private String name;

    @Column(name = "native_name", nullable = false)
    private String nativeName;

    @Column(nullable = false)
    private boolean enabled;

    protected LanguageEntity() {
    }

    public LanguageEntity(String code, String name, String nativeName) {
        this.code = code;
        this.name = name;
        this.nativeName = nativeName;
    }

    public void change(String nextName, String nextNativeName, boolean offered) {
        name = nextName;
        nativeName = nextNativeName;
        enabled = offered;
    }

    public String code() {
        return code;
    }

    public String name() {
        return name;
    }

    public String nativeName() {
        return nativeName;
    }

    public boolean enabled() {
        return enabled;
    }
}
