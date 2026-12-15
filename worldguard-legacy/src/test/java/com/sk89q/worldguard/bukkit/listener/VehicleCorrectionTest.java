package com.sk89q.worldguard.bukkit.listener;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

public class VehicleCorrectionTest {

    private static class Mount implements InvocationHandler {
        final Entity entity;
        Entity parent;
        int ejections;
        int stops;
        int teleports;
        Location destination;

        Mount() {
            entity = (Entity) Proxy.newProxyInstance(Entity.class.getClassLoader(), new Class<?>[]{Entity.class}, this);
        }

        @Override
        public Object invoke(Object self, Method method, Object[] args) {
            String name = method.getName();
            if (name.equals("hashCode")) return System.identityHashCode(self);
            if (name.equals("equals")) return self == args[0];
            if (name.equals("getVehicle")) return parent;
            if (name.equals("eject")) {
                ejections++;
                return true;
            }
            if (name.equals("setVelocity")) {
                assertEquals(new Vector(), args[0]);
                stops++;
                return null;
            }
            if (name.equals("teleport")) {
                parent = null; // Bukkit detaches the entity from its own mount.
                destination = (Location) args[0];
                teleports++;
                return true;
            }
            throw new AssertionError(method);
        }

        void assertReturnedOnce(Location expected) {
            assertEquals(1, ejections);
            assertEquals(1, stops);
            assertEquals(1, teleports);
            assertEquals(expected, destination);
        }
    }

    @Test
    public void returnsEveryMountBeforeLosingTrackOfItsParent() {
        Mount rider = new Mount();
        Mount vehicle = new Mount();
        rider.parent = vehicle.entity;
        Location origin = new Location(null, -4.5, 67, 7.5, 12, 34);
        Location expected = origin.clone();
        PlayerMoveListener.returnVehicleStack(rider.entity, origin);
        rider.assertReturnedOnce(expected.clone().add(0, 1, 0));
        vehicle.assertReturnedOnce(expected.clone().add(0, 1, 0));
        assertEquals(expected, origin);
        assertNotSame(origin, rider.destination);
    }

    @Test
    public void toleratesRepeatedReferencesWithoutMovingAnEntityTwice() {
        Mount mount = new Mount();
        mount.parent = mount.entity;
        Location origin = new Location(null, 0, 64, 0);
        PlayerMoveListener.returnVehicleStack(mount.entity, origin);
        mount.assertReturnedOnce(origin.clone().add(0, 1, 0));
    }
}
