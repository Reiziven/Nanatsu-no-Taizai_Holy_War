package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzSwordItem;
import software.bernie.geckolib.renderer.GeoItemRenderer;

/** Renders a sword as a real 3D model in hand, in the GUI, on the ground and in item frames. */
public class NntzSwordRenderer extends GeoItemRenderer<NntzSwordItem> {
    public NntzSwordRenderer() {
        super(new NntzSwordModel());
    }
}
