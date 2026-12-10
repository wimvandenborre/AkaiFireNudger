package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.CursorRemoteControlsPage;
import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.Device;
import com.bitwig.extension.controller.api.Parameter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/** Bitwig event modulation scoped to a note on the selected drum pad. */
final class StepParameterLocks {
    static final int KNOBS_PER_BANK = 4;
    static final int SLOTS_PER_PAGE = 8;
    enum Bank {
        MIXER("firelock1"),
        USER_1("firelock2");

        final String pageName;

        Bank(String pageName) {
            this.pageName = pageName;
        }
    }
    private static final double INCREMENT = .01;

    static Map<Bank, CursorRemoteControlsPage> createPages(Device device) {
        var pages = new EnumMap<Bank, CursorRemoteControlsPage>(Bank.class);
        for (Bank bank : Bank.values()) {
            String id = bank == Bank.MIXER ? "Fire P-Locks" : "Fire P-Locks 2";
            CursorRemoteControlsPage page = device.createCursorRemoteControlsPage(id, SLOTS_PER_PAGE, "");
            pages.put(bank, page);
            page.pageCount().markInterested();
            page.selectedPageIndex().markInterested();
            page.getName().markInterested();
            page.pageNames().addValueObserver(names -> selectNamedPage(page, bank));
            for (int slot = 0; slot < SLOTS_PER_PAGE; slot++) {
                Parameter parameter = page.getParameter(slot);
                parameter.exists().markInterested();
                parameter.name().markInterested();
            }
        }
        return pages;
    }

    static boolean selectNamedPage(CursorRemoteControlsPage page, Bank bank) {
        String[] names = page.pageNames().get();
        if (names == null) return false;
        int selected = page.selectedPageIndex().get();
        if (selected >= 0 && selected < names.length && bank.pageName.equalsIgnoreCase(names[selected])) {
            return bank.pageName.equalsIgnoreCase(page.getName().get());
        }
        for (int index = 0; index < names.length; index++) {
            if (bank.pageName.equalsIgnoreCase(names[index])) {
                page.selectedPageIndex().set(index);
                break;
            }
        }
        return false;
    }

    static Parameter target(CursorRemoteControlsPage page, int slot) {
        if (page == null || page.pageCount().get() <= 0 || slot >= page.getParameterCount()) return null;
        Parameter parameter = page.getParameter(slot);
        return parameter.exists().get() && !parameter.name().get().isBlank() ? parameter : null;
    }

    static double adjust(NoteStep note, Parameter target, int increment, boolean reset) {
        double before = note.modulation(target);
        double after = reset ? 0 : Math.max(-1, Math.min(1, before + increment * INCREMENT));
        if (before != after) note.setModulation(target, after);
        return after;
    }

    static Map<Integer, Double> capture(NoteStep note, Parameter... targets) {
        Map<Integer, Double> values = new HashMap<>();
        for (int slot = 0; slot < targets.length; slot++) {
            Parameter target = targets[slot];
            if (target != null) values.put(slot, note.modulation(target));
        }
        return Map.copyOf(values);
    }

    static void apply(NoteStep note, Map<Integer, Double> values, Parameter... targets) {
        values.forEach((slot, amount) -> {
            Parameter target = slot < targets.length ? targets[slot] : null;
            if (target != null && note.modulation(target) != amount) note.setModulation(target, amount);
        });
    }
}
