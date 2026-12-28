-- P05 / B2: add document_type to lab_registration_documents, info_updated_at to
-- lab_registration_applications, and relax ck_lab_registration_applications_review so
-- AWAITING_INFORMATION permits reviewed_at IS NULL (Option B; zero data loss).

ALTER TABLE lab_registration_documents
    ADD COLUMN document_type varchar(30) NOT NULL DEFAULT 'OTHER';

ALTER TABLE lab_registration_documents
    ADD CONSTRAINT ck_lab_registration_documents_doc_type
        CHECK (document_type IN ('BUSINESS_LICENSE', 'OTHER'));

ALTER TABLE lab_registration_applications
    ADD COLUMN info_updated_at timestamptz;

ALTER TABLE lab_registration_applications
    DROP CONSTRAINT ck_lab_registration_applications_review;

ALTER TABLE lab_registration_applications
    ADD CONSTRAINT ck_lab_registration_applications_review
        CHECK ((status IN ('APPROVED', 'REJECTED')) = (reviewed_at IS NOT NULL));
