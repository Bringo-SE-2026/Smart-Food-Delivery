package org.example.fooddelivery.domain;

import java.util.ArrayList;
import java.util.List;



public class Restaurant {
    private int id;
    private String name;
    private boolean isOpen;
    private List<MenuItem> menu;

    public Restaurant(){

    }
    public Restaurant(int id,String name,boolean isOpen){
        this.id = id;
        this.name = name;
        this.isOpen = isOpen;
        this.menu = new ArrayList<>();
    }
    public int getId(){
        return id;
    }
    public String getName(){
        return name;
    }
    public boolean isOpen(){
        return isOpen;
    }
    public List<MenuItem> getMenu(){
        return menu;
    }
    public void addMenuItem(MenuItem item){
        this.menu.add(item);
    }
}
