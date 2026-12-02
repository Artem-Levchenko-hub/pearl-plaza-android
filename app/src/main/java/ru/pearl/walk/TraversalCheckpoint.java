package ru.pearl.walk;

/** Test starts for the open-world mechanics without changing story saves. */
enum TraversalCheckpoint {
    FOOD_COURT("Окно фудкорта · 3-й этаж", -58f, FoodCourtWindow.FLOOR_Y, 379.32f, 0f),
    FOOD_COURT_MARK("Окно фудкорта · верхом на Марке", -58f, FoodCourtWindow.FLOOR_Y, 383.8f, 0f),
    ROOF_HAY("Крыша и стог · Коновалова", 287.50f, 0f, 376.8f, (float)(Math.PI*.5)),
    WEB_PROMENADE("Паутина · южный променад", -125f, 0f, 479f, (float)(Math.PI*.5)),
    MOTORCYCLES("Мотопарковка · Черокова, 22", -590.4f, 0f, 277.4f, (float)(-Math.PI*.77));

    final String label;
    final float x,y,z,heading;

    TraversalCheckpoint(String label,float x,float y,float z,float heading){
        this.label=label;
        this.x=x;this.y=y;this.z=z;this.heading=heading;
    }
}
