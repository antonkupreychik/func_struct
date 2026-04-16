package ru.sfera.platform.func_struct_cost.service.comparator;

import java.util.Comparator;
import java.util.List;

public abstract class PathComparator implements Comparator<String> {

    @Override
    public int compare(String o1, String o2) {
        String[] parts1 = o1.split("\\.");
        String[] parts2 = o2.split("\\.");

        int minLen = Math.min(parts1.length, parts2.length);

        for (int i = 0; i < minLen; i++) {
            int cmp = compareComponent(parts1[i], parts2[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(parts1.length, parts2.length);
    }

    private int compareComponent(String comp1, String comp2) {
        String[] split1 = comp1.split("-");
        String[] split2 = comp2.split("-");

        String type1 = split1[0];
        String type2 = split2[0];

        int priority1 = this.getPriority().indexOf(type1);
        int priority2 = this.getPriority().indexOf(type2);

        if (priority1 != priority2) {
            return Integer.compare(priority1, priority2);
        }

        int id1 = Integer.parseInt(split1[1]);
        int id2 = Integer.parseInt(split2[1]);

        return Integer.compare(id2, id1);
    }

    abstract List<String> getPriority();

}
