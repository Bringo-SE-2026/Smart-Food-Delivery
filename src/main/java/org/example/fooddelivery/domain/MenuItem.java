package org.example.fooddelivery.domain;

public class MenuItem {
    private int id;
    private String name;
    private double price;
    private boolean isAvailable;

    public MenuItem(){

    }
    public MenuItem(int id,String name,double price,boolean isAvailable){
        this.id=id;
        this.name=name;
        this.price=price;
        this.isAvailable=isAvailable;
    }
    public int getId(){
        return id;
    }
    public String getName(){
        return name;
    }
    public double getPrice(){
        return price;
    }
    public boolean isAvailable(){
        return isAvailable;
    }
}
