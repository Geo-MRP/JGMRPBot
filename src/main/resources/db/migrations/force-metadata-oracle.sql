/* SPDX-License-Identifier: AGPL-3.0-or-later */
/* Apply once to an existing Oracle database created before force metadata was added. */

ALTER TABLE FORCES ADD (
    MEMBER_COUNT NUMBER(10) DEFAULT 0 NOT NULL CHECK (MEMBER_COUNT >= 0),
    INVITE_INFO  VARCHAR2(4000) DEFAULT 'Not provided' NOT NULL,
    FREEZE_UNTIL NUMBER(19) DEFAULT 0 NOT NULL
);
