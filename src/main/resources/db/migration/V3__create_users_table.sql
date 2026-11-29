-- Users known to the application (see UserEntity), recorded on their first
-- authenticated API request. id is the Keycloak subject. email is stored
-- lowercased; UNIQUE still allows several NULLs (tokens without an email).
CREATE TABLE users (
    id VARCHAR(255) PRIMARY KEY,
    email VARCHAR(254) UNIQUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL
);
