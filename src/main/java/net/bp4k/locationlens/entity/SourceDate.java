package net.bp4k.locationlens.entity;

import java.time.LocalTime;

import jakarta.persistence.Embeddable;

/** Original calendar fields; never interpret a Hijri/Malayalam year as Gregorian. */
@Embeddable
public class SourceDate {

    private int year;
    private int month;
    private int day;
    private LocalTime time;

    protected SourceDate() {
    }

    public SourceDate(int year, int month, int day, LocalTime time) {
        this.year = year;
        this.month = month;
        this.day = day;
        this.time = time;
    }

    public int getYear() {
        return year;
    }

    public int getMonth() {
        return month;
    }

    public int getDay() {
        return day;
    }

    public LocalTime getTime() {
        return time;
    }

}
