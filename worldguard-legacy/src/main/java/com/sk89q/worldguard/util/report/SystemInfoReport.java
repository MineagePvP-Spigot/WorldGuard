/*
 * WorldGuard, a suite of tools for Minecraft
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldGuard team and contributors
 *
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldguard.util.report;

import com.sk89q.worldguard.bukkit.lang.Messages;
import java.lang.management.*;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class SystemInfoReport extends DataReport {

    public SystemInfoReport() {
        super(Messages.text("report.heading.system-information", "System Information"));

        Runtime runtime = Runtime.getRuntime();
        RuntimeMXBean runtimeBean = ManagementFactory.getRuntimeMXBean();
        ClassLoadingMXBean classLoadingBean = ManagementFactory.getClassLoadingMXBean();
        List<GarbageCollectorMXBean> gcBeans = ManagementFactory.getGarbageCollectorMXBeans();
        OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
        ThreadMXBean threadBean = ManagementFactory.getThreadMXBean();

        append(Messages.text("report.label.java", "Java"), Messages.text("report.format.version-detail", "%1% %2% (%3%)",
                System.getProperty("java.vendor"),
                System.getProperty("java.version"),
                System.getProperty("java.vendor.url")));
        append(Messages.text("report.label.operating-system", "Operating System"), Messages.text("report.format.version-detail", "%1% %2% (%3%)",
                System.getProperty("os.name"),
                System.getProperty("os.version"),
                System.getProperty("os.arch")));
        append(Messages.text("report.label.available-processors", "Available Processors"), runtime.availableProcessors());
        append(Messages.text("report.label.free-memory", "Free Memory"), Messages.text("report.value.megabytes", "%1% MB", runtime.freeMemory() / 1024 / 1024));
        append(Messages.text("report.label.max-memory", "Max Memory"), Messages.text("report.value.megabytes", "%1% MB", runtime.maxMemory() / 1024 / 1024));
        append(Messages.text("report.label.total-memory", "Total Memory"), Messages.text("report.value.megabytes", "%1% MB", runtime.totalMemory() / 1024 / 1024));
        append(Messages.text("report.label.system-load-average", "System Load Average"), osBean.getSystemLoadAverage());
        append(Messages.text("report.label.java-uptime", "Java Uptime"), Messages.text("report.value.minutes", "%1% minutes", TimeUnit.MINUTES.convert(runtimeBean.getUptime(), TimeUnit.MILLISECONDS)));

        DataReport startup = new DataReport(Messages.text("report.heading.startup", "Startup"));
        startup.append(Messages.text("report.label.input-arguments", "Input Arguments"), runtimeBean.getInputArguments());
        append(startup.getTitle(), startup);

        DataReport vm = new DataReport(Messages.text("report.heading.virtual-machine", "Virtual Machine"));
        vm.append(Messages.text("report.label.name", "Name"), runtimeBean.getVmName());
        vm.append(Messages.text("report.label.vendor", "Vendor"), runtimeBean.getVmVendor());
        vm.append(Messages.text("report.label.version", "Version"), runtimeBean.getVmVendor());
        append(vm.getTitle(), vm);

        DataReport spec = new DataReport(Messages.text("report.heading.specification", "Specification"));
        spec.append(Messages.text("report.label.name", "Name"), runtimeBean.getSpecName());
        spec.append(Messages.text("report.label.vendor", "Vendor"), runtimeBean.getSpecVendor());
        spec.append(Messages.text("report.label.version", "Version"), runtimeBean.getSpecVersion());
        append(spec.getTitle(), spec);

        DataReport classLoader = new DataReport(Messages.text("report.heading.class-loader", "Class Loader"));
        classLoader.append(Messages.text("report.label.loaded-class-count", "Loaded Class Count"), classLoadingBean.getLoadedClassCount());
        classLoader.append(Messages.text("report.label.total-loaded-class-count", "Total Loaded Class Count"), classLoadingBean.getTotalLoadedClassCount());
        classLoader.append(Messages.text("report.label.unloaded-class-count", "Unloaded Class Count"), classLoadingBean.getUnloadedClassCount());
        append(classLoader.getTitle(), classLoader);

        DataReport gc = new DataReport(Messages.text("report.heading.garbage-collectors", "Garbage Collectors"));
        for (GarbageCollectorMXBean bean : gcBeans) {
            DataReport thisGC = new DataReport(bean.getName());
            thisGC.append(Messages.text("report.label.collection-count", "Collection Count"), bean.getCollectionCount());
            thisGC.append(Messages.text("report.label.collection-time", "Collection Time"), Messages.text("report.value.milliseconds", "%1%ms", bean.getCollectionTime()));
            gc.append(thisGC.getTitle(), thisGC);
        }
        append(gc.getTitle(), gc);

        DataReport threads = new DataReport(Messages.text("report.heading.threads", "Threads"));
        for (ThreadInfo threadInfo : threadBean.dumpAllThreads(false, false)) {
            threads.append(Messages.text("report.label.thread", "#%1% %2%", threadInfo.getThreadId(), threadInfo.getThreadName()), threadInfo.getThreadState());
        }
        append(threads.getTitle(), threads);
    }

}
