package com.demo.experiment.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "variant")
public class Variant {

    @Id
    private int id;
    private String name;
    private int weight;               // percent
    private boolean sendReminders;    // false = holdout

    protected Variant() {             // required by JPA
    }

    public String getName() { return name; }
    public int getWeight() { return weight; }
    public boolean isSendReminders() { return sendReminders; }
}
