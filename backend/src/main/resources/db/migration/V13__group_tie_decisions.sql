CREATE TABLE competition_group_tie_decisions (
    group_id UUID NOT NULL REFERENCES competition_groups(id),
    user_id UUID NOT NULL REFERENCES users(id),
    final_rank INTEGER NOT NULL CHECK (final_rank > 0),
    PRIMARY KEY (group_id, user_id),
    UNIQUE (group_id, final_rank)
);
