ALTER TABLE incident_updates ADD affected_resident_count INT NULL
    CONSTRAINT CK_incident_updates_affected_residents CHECK (affected_resident_count >= 0);
