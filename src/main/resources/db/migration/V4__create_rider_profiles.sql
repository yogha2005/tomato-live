CREATE TABLE rider_profiles
(
    rider_id             UUID                     NOT NULL,
    capacity             INTEGER                  NOT NULL,
    accepting_orders     BOOLEAN                  NOT NULL DEFAULT TRUE,
    last_location_update TIMESTAMP WITH TIME ZONE,
    version              BIGINT                   NOT NULL DEFAULT 0,
    created_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_rider_profiles PRIMARY KEY (rider_id),
    CONSTRAINT fk_rider_profiles_user FOREIGN KEY (rider_id) REFERENCES app_users (id),
    CONSTRAINT ck_rider_profiles_capacity CHECK (capacity > 0)
);

CREATE INDEX ix_rider_profiles_online ON rider_profiles (accepting_orders, last_location_update);