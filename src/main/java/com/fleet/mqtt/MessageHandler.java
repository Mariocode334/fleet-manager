package com.fleet.mqtt;

import com.fleet.database.DroneRepository;
import com.fleet.database.LogRepository;
import com.fleet.model.DroneState;
import com.fleet.model.FleetLog;
import com.fleet.util.AppLogger;
import com.fleet.util.JsonParser;
import com.fleet.validation.MessageValidator;
import com.fleet.validation.SequenceTracker;

public class MessageHandler {
    private final JsonParser jsonParser;
    private final MessageValidator validator;
    private final SequenceTracker sequenceTracker;
    private final DroneRepository droneRepository;
    private final LogRepository logRepository;
    private final AppLogger logger;

    public MessageHandler() {
        this.jsonParser = JsonParser.getInstance();
        this.validator = new MessageValidator();
        this.sequenceTracker = SequenceTracker.getInstance();
        this.droneRepository = DroneRepository.getInstance();
        this.logRepository = LogRepository.getInstance();
        this.logger = AppLogger.getInstance();
    }

    public void handleMessage(String payload) {
        if (payload == null || payload.trim().isEmpty()) {
            logger.error("UNKNOWN", "Received empty message");
            return;
        }

        if (!jsonParser.isValidJson(payload)) {
            logger.error("UNKNOWN", "Invalid JSON format");
            return;
        }

        DroneState state;
        try {
            state = jsonParser.parseMessage(payload);
        } catch (Exception e) {
            logger.error("UNKNOWN", "Failed to parse message: " + e.getMessage());
            return;
        }

        String vehicleIdStr = String.valueOf(state.getVehicleId());

        MessageValidator.ValidationResult validationResult = validator.validate(state);
        if (!validationResult.isValid()) {
            logger.warning(vehicleIdStr, "Validation failed: " + validationResult.getErrorMessage());
            return;
        }

        SequenceTracker.SequenceCheckResult seqResult = sequenceTracker.checkSequence(
                state.getVehicleId(), state.getSequenceNumber());

        if (seqResult.hasPacketLoss()) {
            String logMessage = String.format("Paquetes perdidos detectados. Perdidos: %d", 
                    seqResult.getLostPackets());
            logger.warning(vehicleIdStr, logMessage);

            FleetLog fleetLog = new FleetLog(
                    vehicleIdStr,
                    "WARNING",
                    logMessage,
                    seqResult.getExpectedSequence(),
                    seqResult.getReceivedSequence()
            );
            logRepository.saveLog(fleetLog);

            droneRepository.updatePacketLossTracking(
                    state.getVehicleId(),
                    seqResult.getExpectedSequence() - 1,
                    seqResult.getReceivedSequence(),
                    seqResult.getLostPackets()
            );
        }

        boolean saved = droneRepository.saveDroneState(state);
        if (!saved) {
            logger.warning(vehicleIdStr, "Failed to save state (possible duplicate)");
        }
    }
}
