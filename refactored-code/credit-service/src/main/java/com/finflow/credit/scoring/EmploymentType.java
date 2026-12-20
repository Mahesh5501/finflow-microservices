package com.finflow.credit.scoring;

public enum EmploymentType {
    SALARIED(80),
    SELF_EMPLOYED(60),
    RETIRED(40),
    STUDENT(10),
    UNEMPLOYED(0);

    private final int scorePoints;

    EmploymentType(int scorePoints) {
        this.scorePoints = scorePoints;
    }

    public int scorePoints() {
        return scorePoints;
    }
}
