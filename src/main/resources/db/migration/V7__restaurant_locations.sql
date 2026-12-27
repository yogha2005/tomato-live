CREATE TABLE restaurant_locations
(
    restaurant_id UUID NOT NULL PRIMARY KEY REFERENCES app_users(id),
    latitude NUMERIC(10, 7) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude NUMERIC(10, 7) NOT NULL CHECK (longitude BETWEEN -180 AND 180)
);
