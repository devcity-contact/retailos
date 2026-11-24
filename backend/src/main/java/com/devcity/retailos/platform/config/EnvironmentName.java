package com.devcity.retailos.platform.config;

/** The four environments (Deployment › Environments). Set by the profile of the same name. */
public enum EnvironmentName {
    LOCAL,
    TEST,
    STAGING,
    PROD;

    /** True where real shops or pilot shops connect: no demo data, no Swagger UI, no database clean-up. */
    public boolean isShared() {
        return this == STAGING || this == PROD;
    }
}
