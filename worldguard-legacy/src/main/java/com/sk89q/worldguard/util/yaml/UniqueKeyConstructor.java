/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.util.yaml;

import com.sk89q.worldguard.bukkit.lang.Messages;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;
import org.yaml.snakeyaml.nodes.Tag;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

/** Rejects duplicate explicit keys before legacy SnakeYAML overwrites them. */
public final class UniqueKeyConstructor extends SafeConstructor {
    private boolean checked;

    @Override
    public Object getSingleData(Class<?> type) {
        checked = false;
        return super.getSingleData(type);
    }

    @Override
    public Object getData() {
        checked = false;
        return super.getData();
    }

    @Override
    protected Object constructObject(Node node) {
        if (!checked) {
            checked = true;
            checkMappingKeys(node);
        }
        return super.constructObject(node);
    }

    private void checkMappingKeys(Node root) {
        Set<Node> visited = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
        Deque<Node> pending = new ArrayDeque<Node>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Node node = pending.removeLast();
            if (!visited.add(node)) {
                continue;
            }
            if (node instanceof MappingNode) {
                Set<Object> keys = new HashSet<Object>();
                for (NodeTuple entry : ((MappingNode) node).getValue()) {
                    Node key = entry.getKeyNode();
                    if (key instanceof ScalarNode) {
                        Object value = Tag.MERGE.equals(key.getTag()) ? Tag.MERGE : super.constructObject(key);
                        if (!keys.add(value)) {
                            throw new YAMLException(Messages.text("console.configuration.duplicate-yaml-key", "Duplicate YAML key '%1%' at line %2%",
                                    ((ScalarNode) key).getValue(), key.getStartMark().getLine() + 1));
                        }
                    }
                    pending.add(key);
                    pending.add(entry.getValueNode());
                }
            } else if (node instanceof SequenceNode) {
                pending.addAll(((SequenceNode) node).getValue());
            }
        }
    }
}
