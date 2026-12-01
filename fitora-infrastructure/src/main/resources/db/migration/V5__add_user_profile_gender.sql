-- fitora-infrastructure/src/main/resources/db/migration/V5__add_user_profile_gender.sql
ALTER TABLE fashion.user_profiles
    ADD COLUMN gender VARCHAR(10) CHECK (gender IN ('FEMALE', 'MALE'));