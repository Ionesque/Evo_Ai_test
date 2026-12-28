/*

VEHICLE.CPP - Simple vehicle definition file

Revision History:

02/28/98	MR/GS	Initial Version
02/07/99	AB	Metal Crush 3

*/

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <ctype.h>

#include "global.h"
#include "main.h"
#include "sim.h"
#include "simmath.h"
#include "simobj.h"
#include "2d.h"
#include "visual.h"
#include "displist.h"
//#include "replay.h"
#include "truck.h"
#include "weather.h"
#include "ground.h"
#include "netgame.h"
#include "trstream.h"
#include "race.h"
#include "cockpit.h"
#include "smodel.h"
#include "modeled.h"
#include "spline.h"

/////////////////////////////////////////////////////////////////////////////
//
// Externs
//
/////////////////////////////////////////////////////////////////////////////

extern int	numcheckpoints;
extern int	numberOfLaps;

/////////////////////////////////////////////////////////////////////////////
//
// CVehicle base class, derived from the CBox class
//
/////////////////////////////////////////////////////////////////////////////

int	CVehicle::saveTimingAndScoringFlag = 0;

CVehicle::CVehicle() {
	sc = vehicleScrapePoints;
}

CVehicle::~CVehicle() {
}

//void	CVehicle::forceSummation() {}
//void	CVehicle::momentSum() {}
//void	CVehicle::positionSet() {}
//void	CVehicle::scrapeHandling() {}
//void	CVehicle::orientationHelper() {}
//void	CVehicle::initSimVars() {}

/*

	CVehicle::setupDefault - Setup default values
			       
*/

void	CVehicle::setupDefault() {
	int	timeLoop1;
	int	timeLoop2;

	// Tire positions

	faxle.rtire.static_bpos.x =  4.0f;
	faxle.ltire.static_bpos.x = -4.0f;
	raxle.rtire.static_bpos.x =  4.0f;
	raxle.ltire.static_bpos.x = -4.0f;

	faxle.rtire.static_bpos.y = -4.0f;
	faxle.ltire.static_bpos.y = -4.0f;
	raxle.rtire.static_bpos.y = -4.0f;
	raxle.ltire.static_bpos.y = -4.0f;

	faxle.rtire.static_bpos.z =  5.67f;
	faxle.ltire.static_bpos.z =  5.67f;
	raxle.rtire.static_bpos.z = -4.0f;
	raxle.ltire.static_bpos.z = -4.0f;

//	faxle.rtire.static_bpos.z =  4.0f;
//	faxle.ltire.static_bpos.z =  4.0f;
//	raxle.rtire.static_bpos.z = -5.0f;
//	raxle.ltire.static_bpos.z = -5.0f;

	// Tire widths

//	faxle.rtire.width = 4.0f;  // WHY IS THIS 4.0 AND NOT 3.0????? - AB
//	faxle.ltire.width = 4.0f;  //
//	raxle.rtire.width = 4.0f;  //   I'll leave it so that MTM1 trucks 
//	raxle.ltire.width = 4.0f;  //   maintain expected performance...

	faxle.rtire.width = 1.25f; // JO - Added to convert to real trucks.
	faxle.ltire.width = 1.25f; //
	raxle.rtire.width = 1.25f; //
	raxle.ltire.width = 1.25f; //

	// Tire radii

//	faxle.rtire.radius = 3.0f;
//	faxle.ltire.radius = 3.0f;
//	raxle.rtire.radius = 3.0f;
//	raxle.ltire.radius = 3.0f;

	faxle.rtire.radius = 1.9f; //  JO - Added to convert to real trucks.
	faxle.ltire.radius = 1.9f; //
	raxle.rtire.radius = 1.9f; //
	raxle.ltire.radius = 1.9f; //

	// Tire CFs

	faxle.rtire.CF = 1.75f;
	faxle.ltire.CF = 1.75f;
	raxle.rtire.CF = 1.75f;
	raxle.ltire.CF = 1.75f;
	faxle.rtire.origCF = faxle.rtire.CF;
	faxle.rtire.initCF = faxle.rtire.CF;
	faxle.ltire.origCF = faxle.ltire.CF;
	faxle.ltire.initCF = faxle.ltire.CF;
	raxle.rtire.origCF = raxle.rtire.CF;
	raxle.rtire.initCF = raxle.rtire.CF;
	raxle.ltire.origCF = raxle.ltire.CF;
	raxle.ltire.initCF = raxle.ltire.CF;
	origTirecfMod = 0.0;

	// Axles

	faxle.bpos.x = 0.0f;
	faxle.bpos.y = -4.0f;
	faxle.bpos.z = 5.67f;
	faxle.rtire.spring_arm = 5.0f;
	faxle.ltire.spring_arm = -5.0f;

	raxle.bpos.x = 0.0f;
	raxle.bpos.y = -4.0f;
	raxle.bpos.z = -4.0f;
	raxle.rtire.spring_arm = 5.0f;
	raxle.ltire.spring_arm = -5.0f;
	
	faxle.lTirePct = 0.5f;
	faxle.rTirePct = 0.5f;

	faxle.axleBias = 1.0f; // JO - Added to tweak trucks balance.
	raxle.axleBias = 1.0f; // JO - Added to tweak trucks balance.

//	faxle.ixx = 15000.0f;
//	raxle.ixx = 15000.0f;
	faxle.ixx = 3750.0f; // JO - Added to make trucks real.
	raxle.ixx = 7500.0f;

//	faxle.weight = 2000.0f;
//	raxle.weight = 2000.0f;
	faxle.weight = 500.0f;
	raxle.weight = 500.0f;

//	dry_weight = 6000.0f;	// vehicle weight without fuel
	dry_weight = 3000.0f;

	// Suspension spring rates
	//   0.6 (last divide) is the static spring compression desired

	faxle.spring_rate = ((-raxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / fSTATIC_SPRING_COMPRESSION;
//	                    * 0.5f) / STATIC_SPRING_COMPRESSION;
	raxle.spring_rate = ((faxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / rSTATIC_SPRING_COMPRESSION;
//	                    * 0.5f) / STATIC_SPRING_COMPRESSION;

//	faxle.spring_rate = 2500.0f;
//	raxle.spring_rate = 2500.0f;

	// Suspension damping rates

	faxle.damping_cf = 3.5f * (float)sqrt(faxle.spring_rate);
	raxle.damping_cf = 3.5f * (float)sqrt(raxle.spring_rate);
//	faxle.damping_cf = 120.0f;
//	raxle.damping_cf = 120.0f;

	// Suspension frictional damping

	faxle.damping_friction = 10.0f;
	raxle.damping_friction = 10.0f;

	faxle.maxangle = MAX_AXLE_ANGLE;
	raxle.maxangle = MAX_AXLE_ANGLE;
// JO - Added capability to adjust front and rear compression seperately.
//	faxle.maxcompr = (float)MAX_COMPRESSION;
	faxle.maxcompr = (float)fMAX_COMPRESSION;
//	raxle.maxcompr = (float)MAX_COMPRESSION;
	raxle.maxcompr = (float)rMAX_COMPRESSION;
	faxle.angle = 0.0f;
	raxle.angle = 0.0f;

//	faxle.torque_pct = 0.2f;
//	raxle.torque_pct = 0.8f;
	faxle.torque_pct = 0.2f; // JO - Truck stuff
	raxle.torque_pct = 0.8f;

	faxle.slipDiffType = eSlipDiffTypeOpen;
	raxle.slipDiffType = eSlipDiffTypeOpen;

	// Transmission

//	xm.final_drive = 15.0f;			// rear end gear ratio
//	xm.final_drive = 1.185f;		// rear end gear ratio
	xm.final_drive = 5.86f;			// final drive gear ratio
	xm.origFinal_drive = xm.final_drive;	// Store off original final drive
	xm.axle_ratio  = 1.0f;			// axle gear ratio
	xm.xfrLowRatio = 2.72f;			// Low gear ratio for FOUR wheel drive transfer case
	xm.finalRatio = xm.final_drive * xm.axle_ratio * xm.xfrLowRatio;
	xm.pct_loss = 0.0f;

	xm.gear = 4;				// Starting gear
	xm.maxGear = 9;				// The highest gear available

	xm.gear_ratio[1] =  0.000f;		// gear ratios   park gear
	xm.gear_ratio[2] = -2.20f;		//               reverse gear
	xm.gear_ratio[3] =  0.000f;		//               neutral gear
//	xm.gear_ratio[4] = 40.467f;		//               1st gear
//	xm.gear_ratio[5] = 24.017f;		//               2nd gear
//	xm.gear_ratio[6] = 16.450f;		//               3rd gear
	xm.gear_ratio[4] =  4.010f;		//               1st gear
	xm.gear_ratio[5] =  2.320f;		//               2nd gear
	xm.gear_ratio[6] =  1.400f;		//               3rd gear
	xm.gear_ratio[7] =  1.000f;		//               4th gear
	xm.gear_ratio[8] =  0.730f;		//               5th gear
	xm.gear_ratio[9] =  0.400f;		//               6th gear
//	xm.gear_ratio[4] = 15.467f;		//               1st gear
//	xm.gear_ratio[5] =  7.017f;		//               2nd gear
//	xm.gear_ratio[6] =  3.450f;		//               3rd gear
//	xm.gear_ratio[7] =  3.450f;		//               4th gear
//	xm.gear_ratio[8] =  3.450f;		//               5th gear
//	xm.gear_ratio[9] =  3.450f;		//               6th gear

	xm.gearInertia[1] =  0.000f;		// gear inertias park gear
	xm.gearInertia[2] =  1.300f;		//               reverse gear
	xm.gearInertia[3] =  0.000f;		//               neutral gear
	xm.gearInertia[4] =  1.100f;		//               1st gear
	xm.gearInertia[5] =  0.900f;		//               2nd gear
	xm.gearInertia[6] =  0.700f;		//               3rd gear
	xm.gearInertia[7] =  0.500f;		//               4th gear
	xm.gearInertia[8] =  0.300f;		//               5th gear
	xm.gearInertia[9] =  0.100f;		//               6th gear

	xm.type = eXmissionTypeManual;

	// Engine

	eng.rpm = 0.0f;				// Engine rpm
	eng.fuel_consum = 0.0f;
	eng.friction_cf = 0.0f;
//	eng.trq_mag = 900.0f;			// torque curve coefficient
//	eng.trqc2 = (float)-1.25E-8;		// torque curve coefficient
//	eng.trqc1 = (float)1.0E-4;		// torque curve coefficient
//	eng.trqc  = 0.8f;			// torque curve coefficient
	eng.trq_mag = 1700.0f;			// torque curve coefficient
	eng.trqc2 = (float)-2.367E-8;		// torque curve coefficient
	eng.trqc1 = (float)9.467E-5;		// torque curve coefficient
	eng.trqc  = 0.905f;			// torque curve coefficient
	eng.redline = 8500.0f;			// engine redline
	eng.redlineTimer = MAX_ENG_BLOW_TIMER;
	eng.upshift_rpm = 4500.0f;		// Autoshift upshift rpm
	eng.dnshift_rpm = 2000.0f;		// Autoshift downshift rpm
	eng.maxHP = 0.0f;			// maximum horsepower output (HP)
	eng.maxHPRPM = 0.0f;			// rpm at maximum horsepower output (HP)
	eng.maxTorque = 0.0f;			// maximum torque output (ft*lbs)
	eng.maxTorqueRPM = 0.0f;		// rpm at maximum torque output (ft*lbs)
	eng.torqueTableCount = 0;
	eng.type = eEngineUnknown;
	eng.aspiration = eEngineAspNormal;
	eng.displacement = 0.0f;

	// Fuel

	fuel.bpos.zero();
	fuel.weight = 0.0f;

	// Non-struct data

//	frontal_area = 75.0f;			// vehicle frontal area
//	planform_area = 150.0f;			// vehicle planform area
//	side_area = 125.0f;			// vehicle side area
	refArea.z = 75.0f;			// vehicle frontal area
	refArea.y = 150.0f;			// vehicle planform area
	refArea.x = 125.0f;			// vehicle side area
	CD = 1.5f;				// vehicle drag coefficient
	CL = 1.5f;				// vehicle lift coefficient
//	CY = 5.0f;				// vehicle side coefficient
//	CD = 0.5f;				// vehicle drag coefficient
//	CL = 0.5f;				// vehicle lift coefficient
	CY = 5.0f;				// vehicle side coefficient
	clp = -0.2f;
	cmq = -0.2f;
	cnr = -0.4f;
//	iyy = 5000.0f;				// pitch moment of inertia
//	ixx = 5000.0f;				// roll moment of inertia
//	izz = 7500.0f;				// yaw moment of inertia
	iyy = 2500.0f;				// pitch moment of inertia
	ixx = 2500.0f;				// roll moment of inertia
	izz = 3750.0f;				// yaw moment of inertia
	cgoffset.x = 0.0f;
//	cgoffset.y = -2.0f;
//	cgoffset.y = -3.0f;
	cgoffset.y = 0.5f; // JO - Added to make trucks real.
	cgoffset.z = 0.0f;
	cgModifier.zero();
	drive_type = FOUR_WHEEL_DRIVE;		// drive type (2WD, 4WD, AWD)
	driveMode = FOUR_WHEEL_DRIVE_HIGH_MODE;	// The drive mode defaults to 4 Wheel Drive.
	steering_scaler = 0.4f;
	max_brake_force_pct = 1.0f;
	brakeBalance = 0.5f;			// Brake balance
	ebrakeFlag = 0;				// ebrake defaults to off
	frontSuspType = eSuspTypeInd;		// Front suspension type. 0 = Ind. 1 = Live.
	rearSuspType = eSuspTypeLive;		// Rear suspension type.  0 = Ind. 1 = Live.
	frontSuspSpringType = eSuspSpringTypeCoil;// Front suspension spring type
	rearSuspSpringType = eSuspSpringTypeLeaf; // Rear suspension spring type
	torqueGain	= 1.0f;			// % AI torque gain. Anything greater than 1.0 is an increase.
	tireGripGain	= 1.0f;			// % AI tire grip gain. Anything greater than 1.0 is an increase.

//	if (frontSuspType == eSuspTypeInd) {
//		faxle.spring_rate *= 0.5F;
//		faxle.damping_cf *= 0.5F;
//	}

//	if (rearSuspType == eSuspTypeInd) {
//		raxle.spring_rate *= 0.5F;
//		raxle.damping_cf *= 0.5F;
//	}

	driverHead.initBPos.zero();
	whipAntenna.bPos.zero();

//	psi = 0.0f;//hinit;
//	wPos.x = 0.0f;//xinit;
//	wPos.z = 0.0f;//zinit;
//	wPos.y = fGroundHeight(wPos.z, wPos.x);
//	wPos.y += 6.0f;
//	ship.y = (int)(wPos.y * 256.0f);

//	xinit += 0.0f;
//	zinit += 250.0f;
//	hinit += 0.0f;
//	dinit *= 0.5f;

	// Autopilot

	ap.speed = 0.0f;
//BOMB	ap.speed_gain = 0.1f;
	ap.speed_gain = 1.2f;

	ap.accel_gain = 0.0f;
	ap.accel_gain = 0.05f;

//	ap.course_gain = 0.007f;
//////	ap.course_gain = 0.095f;

	ap.course_gain = 0.75f;
	ap.course_gain = 1.00f;

//	ap.course_gain = 0.005f;	went with for a while
//	ap.course_gain = 0.01f;	original
////	ap.coupler_gain = 1.0f;	original
//	ap.coupler_gain = 13.3f;

//	ap.coupler_gain = 15.0f;
	ap.coupler_gain = 22.0f;

//	ap.steer_gain = 0.4f;	original
//	ap.steer_gain = 0.5f;	went with for a while
//////	ap.steer_gain = 6.66f;
	ap.steer_gain = 6.66f;
//	ap.steer_gain = 0.25f;

	ap.decel_k = 0.0f;
	ap.zaccel = 0.0f;
	ap.time2end = 0.0f;
// The following commented out as it overwrote new situation save states
//	ap.autopilot = 0;
//	ap.dragTimer = 0.0f;
//	ap.staged = 0;
//	ap.nextcheckpoint = 0;
//	ap.totalracetime = 0.0f;
//	ap.laps = 0;
//	ap.bonusLaps = 0;
//	ap.finishedRace = 0;
//	ap.fastestLap = 0.0f;
//	for (timeLoop1 = 0; timeLoop1 < MAX_LAPS; timeLoop1++) {
//		ap.lapTime[timeLoop1] = 0.0f;
//		for (timeLoop2 = 0; timeLoop2 < MAX_CHECKPOINTS; timeLoop2++) {
//			ap.time2checkpoint[timeLoop1][timeLoop2] = 0.0f;
//		}
//	}

	// Scrape points

	sc[1].pt.x =  -3.17f;	// left front bumper
	sc[1].pt.y =   0.0f;
	sc[1].pt.z =   8.0f;
	sc[2].pt.x =   3.17f;	// right front bumper
	sc[2].pt.y =   0.0f;
	sc[2].pt.z =   8.0f;
	sc[3].pt.x =  -3.17f;	// left hood
	sc[3].pt.y =   2.33f;
	sc[3].pt.z =   8.0f;
	sc[4].pt.x =   3.17f;	// right hood
	sc[4].pt.y =   2.33f;
	sc[4].pt.z =   8.0f;
	sc[5].pt.x =  -2.33f;	// left front cab
	sc[5].pt.y =   4.33f;
	sc[5].pt.z =   2.0f;
	sc[6].pt.x =   2.33f;	// right front cab
	sc[6].pt.y =   4.33f;
	sc[6].pt.z =   2.0f;
	sc[7].pt.x =  -3.17f;	// left rear cab
	sc[7].pt.y =   4.67f;
	sc[7].pt.z =  -1.33f;
	sc[8].pt.x =   3.17f;	// right rear cab
	sc[8].pt.y =   4.67f;
	sc[8].pt.z =  -1.33f;
	sc[9].pt.x =  -3.17f;	// left tailgate
	sc[9].pt.y =   2.66f;
	sc[9].pt.z =  -8.0f;
	sc[10].pt.x =  3.17f;	// right tailgate
	sc[10].pt.y =  2.66f;
	sc[10].pt.z = -8.0f;
	sc[11].pt.x = -3.17f;	// left rear bumper
	sc[11].pt.y =  0.0f;
	sc[11].pt.z = -8.0f;
	sc[12].pt.x =  3.17f;	// right rear bumper
	sc[12].pt.y =  0.0f;
	sc[12].pt.z = -8.0f;

	// Detail levels

	truckDetail = HIGH_DETAIL_TRUCK;
	tireDetail = HIGH_DETAIL_TIRE;

	// General stats

	sprintf(truckName,"Truck %d",number + 1);
	strcpy(truckMake,"Custom");
	strcpy(truckModel,"Custom");
	strcpy(truckClass,"Custom");
	truckQuickClass = eQuickClassNone;
	truckModelYear = 2000;
	truckCost = 0;
	truckLength = 0.0f;
	truckWidth = 0.0f;
	truckHeight = 0.0f;
	truckWheelbase = 0.0f;
	truckFrontTrack = 0.0f;
	truckRearTrack = 0.0f;
	truckAcceleration = 0.0f;
	truckTopSpeed = 0.0f;
	truckHandling = 0.0f;

	// Special parts

	specialParts.intakePos.zero();
	specialParts.drivingLightsFlag = 0;
	specialParts.fogLightsBushBarFlag = 0;
	specialParts.fogLightsRoofFlag = 0;
	specialParts.skidPlateFlag = 0;
	specialParts.winchFlag = 0;
	specialParts.bushBarFlag = 0;
	specialParts.whipAntennaFlag = 0;
	specialParts.lightIntensity = 3.5f;
	specialParts.lightFalloff = 125.0f;
	specialParts.lightZoom = 1.0f / tan(DEG2RAD(80.0f / 2.0f));

	// Other data

	strcpy(panelName,"NULL");
	strcpy(waveFile,"default.wav");
	strcpy(waveFile1,"default.wav");
	strcpy(waveFile2,"default.wav");

	setSkillLevel(skillLevel);

}

/*

	setupFogLights - Set up fog lights

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupFogLights(const int *pList, int pCount) {
	int	i, j, k, l;
	char	optionalPartName[80];

	// Make sure there is part information

	if (gRace->partCount < 1 || pCount < 1) return;

	// Check each part the driver owns

	for (i = 0; i < pCount; i++) {

		// Get part

		STruckPart *part = &gRace->partList[pList[i]];

		// Set up fog lights

		if (part->modelCount > 0) {

			for (j = 0; j < part->modelCount; j++) {

				strcpy(optionalPartName,getVehiclePartName(part->modelList[j]));
				strupr(optionalPartName);
				if (!strstr(optionalPartName,"FOG")) continue;

				if (detailLevelModelExists(this,HIGH_DETAIL_TRUCK)) {

					C3DModel *model = getTruckModel(this,HIGH_DETAIL_TRUCK);

					// Turn on fog light

					for (l = 0; l < model->getPartCount(); l++) {
						if (stricmp(model->getPartName(l),optionalPartName) == 0) {
							addTruckFogLight(this,model->getPartName(l));
							break;
						}
					}
				}
			}
		}
	}

}

/*

	setupModelParts - Set up model parts

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupModelParts(const int *pList, int pCount) {
	int	i, j, k, l;
	char	optionalPartName[80];

	// Make sure there is part information

	if (gRace->partCount < 1 || pCount < 1) return;

	// Set up each part the driver owns

	for (i = 0; i < pCount; i++) {

		// Get part

		STruckPart *part = &gRace->partList[pList[i]];

		// Set up part models

		if (part->modelCount > 0) {

			for (j = 0; j < part->modelCount; j++) {

				for (k = 0; k < MAX_TRUCK_DETAIL_LEVELS; k++) {

					if (detailLevelModelExists(this,k)) {

						C3DModel *model = getTruckModel(this,k);
//						C3DModel *backupModel = getBackupTruckModel(this,k);

						// Turn on part model

						for (l = 0; l < model->getPartCount(); l++) {
							// If low-detail model, only allow low-detail parts
							sprintf(optionalPartName,"%s%s",getVehiclePartName(part->modelList[j]),(k == LOW_DETAIL_TRUCK) ? "L" : "");
							if (stricmp(model->getPartName(l),optionalPartName) == 0) {
								model->setPartStatus(l,1);
//								backupModel->setPartStatus(l,1);
								break;
							}
						}
					}
				}
			}
		}
	}

}

/*

	setupPerformanceParts - Set up performance parts

	NOTE: This routine only modifies CVehicle member variables

	      It SHOULD NOT load up, cache, or parse through any models!!

*/

void	CVehicle::setupPerformanceParts(const int *pList, int pCount) {
	int	i, j;

	// Make sure there is part information

	if (gRace->partCount < 1 || pCount < 1) return;

	// Reset performance part modifiers

	float aeroMod   = 0.0f;
	float brakeMod  = 0.0f;
	float cgMod     = 0.0f;
	float tirecfMod = 0.0f;
	float torqueMod = 0.0f;
	float weightMod = 0.0f;
	float weightAdd = 0.0f;

	// Set up modifiers for each part the driver owns

	for (i = 0; i < pCount; i++) {

		// Get part

		STruckPart *part = &gRace->partList[pList[i]];

		// Add performance part modifiers

		aeroMod   += part->aeroMod;
		brakeMod  += part->brakeMod;
		cgMod     += part->cgMod;
		tirecfMod += part->tirecfMod;
		torqueMod += part->torqueMod;
		if (part->weightMod < -1.0f || part->weightMod > 1.0f) {
			weightAdd += part->weightMod;
		} else {
			weightMod += part->weightMod;
		}

	}

	// Clamp performace part modifiers

	if      (aeroMod   < -1.0f) aeroMod   = -1.0f;
	else if (aeroMod   >  1.0f) aeroMod   =  1.0f;
	if      (brakeMod  < -1.0f) brakeMod  = -1.0f;
	else if (brakeMod  >  1.0f) brakeMod  =  1.0f;
	if      (cgMod     < -1.0f) cgMod     = -1.0f;
	else if (cgMod     >  1.0f) cgMod     =  1.0f;
	if      (tirecfMod < -1.0f) tirecfMod = -1.0f;
	else if (tirecfMod >  1.0f) tirecfMod =  1.0f;
	if      (torqueMod < -1.0f) torqueMod = -1.0f;
	else if (torqueMod >  1.0f) torqueMod =  1.0f;
	if      (weightMod < -1.0f) weightMod = -1.0f;
	else if (weightMod >  1.0f) weightMod =  1.0f;

	// @JO 08.15.00 - Don't forget to remove this.
//	aeroMod   = 0.0f;
//	brakeMod  = 0.0f;
	cgMod     = 0.0f;
	tirecfMod = 0.0f;
//	torqueMod = 0.0f;
//	weightMod = 0.0f;
//	weightAdd = 0.0f;
	
	// Adjust aero

	CD += CD * aeroMod;

	// Adjust brake

	max_brake_force_pct += max_brake_force_pct * brakeMod;

	// Adjust CG

	cgModifier += cgModifier * cgMod;

	// Adjust tire CF

	origTirecfMod = tirecfMod;
	faxle.rtire.CF = faxle.rtire.origCF + (faxle.rtire.origCF * tirecfMod);
	faxle.ltire.CF = faxle.ltire.origCF + (faxle.ltire.origCF * tirecfMod);
	raxle.rtire.CF = raxle.rtire.origCF + (raxle.rtire.origCF * tirecfMod);
	raxle.ltire.CF = raxle.ltire.origCF + (raxle.ltire.origCF * tirecfMod);
	faxle.rtire.initCF = faxle.rtire.CF;
	faxle.ltire.initCF = faxle.ltire.CF;
	raxle.rtire.initCF = raxle.rtire.CF;
	raxle.ltire.initCF = raxle.ltire.CF;

	// Adjust torque

//	? = torqueMod;

	int horizontalTorqueCurve = 1;

	for (i = 0; i < eng.torqueTableCount; i++) {
		eng.torqueTable[i] += eng.torqueTable[i] * torqueMod;
		if (eng.torqueTable[i] != eng.torqueTable[0]) horizontalTorqueCurve = 0;
	}

	// Adjust weight

	dry_weight += (dry_weight + faxle.weight + raxle.weight) * weightMod;
	dry_weight += weightAdd;

	// Reset moments of inertia due to changes
// @JO 9.12.00 - Commented out the code below to stop vehicles from getting jiggy at the start of a race.
//	ixx = (1.0f / 12.0f) * ((dry_weight + faxle.weight + raxle.weight) / 32.6f) * 
//	                        (truckHeight * truckHeight + truckLength * truckLength);
//	iyy = (1.0f / 12.0f) * ((dry_weight + faxle.weight + raxle.weight) / 32.6f) * 
//	                        (truckWidth * truckWidth + truckLength * truckLength);
//	izz = (1.0f / 12.0f) * ((dry_weight + faxle.weight + raxle.weight) / 32.6f) * 
//	                        (truckHeight * truckHeight + truckWidth * truckWidth);
//
//	// Multiply by 4 for the IZZ calculation because IZZ needs to be larger for better truck feel
//
//	izz *= 4.0f;
//
	// Set up any other "special parts" the driver owns

	float	lift = 0.0f;
	float	springs = 0.0f;
	char	tire[80] = "";

	for (i = 0; i < pCount; i++) {

		// Get part

		STruckPart *part = &gRace->partList[pList[i]];

		// Check for forced induction

		if	(stricmp(part->code,"Supercharger") == 0) eng.aspiration = eEngineAspSupercharged;
		else if (stricmp(part->code,"Turbocharger") == 0) eng.aspiration = eEngineAspTurbocharged;

		// Check for 4WD capability

		else if (stricmp(part->code,"RaceTransferCase") == 0) {
			if (drive_type == TWO_WHEEL_DRIVE) drive_type = FOUR_WHEEL_DRIVE;
		}

		// Check for LSDs

		else if (stricmp(part->code,"FrontLSD") == 0) faxle.slipDiffType = eSlipDiffTypeLimited;
		else if (stricmp(part->code,"RearLSD" ) == 0) raxle.slipDiffType = eSlipDiffTypeLimited;

		// Check for lift kit

		else if (stricmp(part->code,"2LiftKit") == 0)  lift = 2.0f;
		else if (stricmp(part->code,"4LiftKit") == 0)  lift = 4.0f;
		else if (stricmp(part->code,"6LiftKit") == 0)  lift = 6.0f;
		else if (stricmp(part->code,"8LiftKit") == 0)  lift = 8.0f;
		else if (stricmp(part->code,"10LiftKit") == 0) lift = 10.0f;
		else if (stricmp(part->code,"12LiftKit") == 0) lift = 12.0f;
		else if (stricmp(part->code,"14LiftKit") == 0) lift = 14.0f;

		// Check for springs

		else if (stricmp(part->code,"12RaceSprings") == 0) springs = 12.0f;
		else if (stricmp(part->code,"18RaceSprings") == 0) springs = 18.0f;
		else if (stricmp(part->code,"24RaceSprings") == 0) springs = 24.0f;
		else if (stricmp(part->code,"30RaceSprings") == 0) springs = 30.0f;
		else if (stricmp(part->code,"36RaceSprings") == 0) springs = 36.0f;

		// Check for tires

		else if (stricmp(part->code,"31Tire") == 0) strcpy(tire,"31x10_");
		else if (stricmp(part->code,"33Tire") == 0) strcpy(tire,"33x12_");
		else if (stricmp(part->code,"35Tire") == 0) strcpy(tire,"35x12_");
		else if (stricmp(part->code,"37Tire") == 0) strcpy(tire,"37x12_");
		else if (stricmp(part->code,"38Tire") == 0) strcpy(tire,"38x15_");
		else if (stricmp(part->code,"44Tire") == 0) strcpy(tire,"44x15_");
		else if (stricmp(part->code,"31RaceTire") == 0) strcpy(tire,"31x10_");
		else if (stricmp(part->code,"33RaceTire") == 0) strcpy(tire,"33x12_");
		else if (stricmp(part->code,"35RaceTire") == 0) strcpy(tire,"35x12_");
		else if (stricmp(part->code,"37RaceTire") == 0) strcpy(tire,"37x12_");

		// Check for other parts

		else if (stricmp(part->code,"Snorkel"          ) == 0) specialParts.intakePos = CVector(1.0,1.0,1.0);
		else if (stricmp(part->code,"DrivingLights"    ) == 0) specialParts.drivingLightsFlag = 1;
		else if (stricmp(part->code,"FogLights"        ) == 0) specialParts.fogLightsBushBarFlag = 1;
		else if (stricmp(part->code,"HighDrivingLights") == 0) specialParts.fogLightsRoofFlag = 1;
		else if (stricmp(part->code,"Skidplates"       ) == 0) specialParts.skidPlateFlag = 1;
		else if (stricmp(part->code,"Winch"            ) == 0) specialParts.winchFlag = 1;
		else if (stricmp(part->code,"Bushguard"        ) == 0) specialParts.bushBarFlag = 1;
		else if (stricmp(part->code,"Antenna"          ) == 0) specialParts.whipAntennaFlag = 1;

	}

	// Add lift kit

	if (lift > 0.0f) {
		lift /= 12.0f;
		faxle.rtire.static_bpos.y -= lift;
		faxle.ltire.static_bpos.y -= lift;
		raxle.rtire.static_bpos.y -= lift;
		raxle.ltire.static_bpos.y -= lift;
		faxle.bpos.y = faxle.rtire.static_bpos.y;
		raxle.bpos.y = raxle.rtire.static_bpos.y;
	}

	// Add springs

	if (springs > 0.0f) {
		springs /= 12.0f;
		faxle.maxcompr = springs;
		raxle.maxcompr = springs;
	}

	// Add tires

	if (tire[0] != '\0') {
		sprintf(tireModelNameL[HIGH_DETAIL_TIRE]  ,"%s16l.smf",tire);
		sprintf(tireModelNameR[HIGH_DETAIL_TIRE]  ,"%s16r.smf",tire);
		sprintf(tireModelNameL[MEDIUM_DETAIL_TIRE],"%s12l.smf",tire);
		sprintf(tireModelNameR[MEDIUM_DETAIL_TIRE],"%s12r.smf",tire);
		sprintf(tireModelNameL[LOW_DETAIL_TIRE]   ,"%s08l.smf",tire);
		sprintf(tireModelNameR[LOW_DETAIL_TIRE]   ,"%s08r.smf",tire);
		visualTrackScalar = 1.0f;
	}

	// Add ground light

	float lightFOV = 80.0f;
	if (specialParts.drivingLightsFlag) {
		specialParts.lightIntensity += 0.5f;
		specialParts.lightFalloff += 25.0f;
		lightFOV += 10.0f;
	}
	if (specialParts.fogLightsBushBarFlag) {
		specialParts.lightIntensity += 0.5f;
		specialParts.lightFalloff += 25.0f;
		lightFOV += 5.0f;
	}
	if (specialParts.fogLightsRoofFlag) {
		specialParts.lightIntensity += 0.5f;
		specialParts.lightFalloff += 25.0f;
		lightFOV += 5.0f;
	}
	specialParts.lightZoom = 1.0f / tan(DEG2RAD(lightFOV / 2.0f));

	// Adjust any remaining stats

	if (torqueMod > 0.0f) {
		float maxTorque = -99999.9f;
		float maxHP = -99999.9f;
		int maxTorqueRPM;
		int maxHPRPM;
		if (horizontalTorqueCurve) {
			maxTorque = eng.torqueTable[0];
			maxTorqueRPM = eng.maxTorqueRPM;
			maxHP = eng.maxHP + eng.maxHP * torqueMod;
			maxHPRPM = eng.maxHPRPM;
		} else if (eng.torqueTableCount >= 4) {
			CSpline torqueCurve;
			for (i = 0; i < eng.torqueTableCount - 3; i++) {
				for (j = 0; j < 10; j++) {
					int rpm = ((i + 1) * 10 + j) * 50;
					if (rpm > eng.redline) break;
					torqueCurve.setParameter(float(j) / 10.0f);
					float torque = torqueCurve.scalar(eng.torqueTable[i+0],eng.torqueTable[i+1],eng.torqueTable[i+2],eng.torqueTable[i+3]);
					if (torque > maxTorque) {
						maxTorque = torque;
						maxTorqueRPM = rpm;
					}
					float hp = torque * rpm / 5252.0f;
					if (hp > maxHP) {
						maxHP = hp;
						maxHPRPM = rpm;
					}
				}
			}
		}
		if (maxTorque > eng.maxTorque) {
			eng.maxTorque = maxTorque;
			eng.maxTorqueRPM = maxTorqueRPM;
		}
		if (maxHP > eng.maxHP) {
			eng.maxHP = maxHP;
			eng.maxHPRPM = maxHPRPM;
		}
	}

}

/*

	setupAxle - Repositon axle from user defined truck

*/

void	CVehicle::setupAxle() {
	faxle.bpos.z = faxle.rtire.static_bpos.z;
	raxle.bpos.z = raxle.rtire.static_bpos.z;
}

/*

	setupCalc - Calculate values based on vehicle settings

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupCalc() {
	float	tempthing, tempthing2;

	// !FIXME! - Let's just auto-generate new scrape points for now, but 
	//           these values really need to be saved in the .TRK file!!

//	generateScrapePoints();

	// MTM1 trucks need this info or the lights will be in the wrong place!

	if (truckVersion == 1) generateScrapePoints();

//	axlebarOffset = getTruckUndercarriageMinYVertex(this,1);
//	driveshaftPos = axlebarOffset;
//	driveshaftPos.x =  0.0f;
//	driveshaftPos.y += 0.7f;
//	if (truckVersion == 2) {
//		strcpy(barTextureName,"axlebar2.raw");
//		strcpy(shockTextureName,"shock2.raw");
//	}

	// !FIXME! - Calculate driver's head position if necessary

//	setupDriverHeadPos();

	// !FIXME! - Calculate whip antenna position if necessary

//	setupWhipAntennaPos();

	// Calculate intake position

	setupIntakePos();

	// Tire dimensions

	// Warning!: Tire models should be saved such that the widest diameter 
	//           is oriented along the Z or Y axis

	C3DModel *tireModel = getTireModel(tireModelNameL[HIGH_DETAIL_TIRE]);

	CVector modelSize = getModelSize(tireModel);
	faxle.ltire.radius = simMax(modelSize.z,modelSize.y) * 0.5f;
	faxle.rtire.radius = faxle.ltire.radius;
	raxle.ltire.radius = faxle.ltire.radius;
	raxle.rtire.radius = faxle.ltire.radius;

	faxle.ltire.width = getModelSize(tireModel).x;
	faxle.rtire.width = faxle.ltire.width;
	raxle.ltire.width = faxle.ltire.width;
	raxle.rtire.width = faxle.ltire.width;

	// @AB 1.25.00 - John wants to calculate the cgoffset.y (so that all trucks are equal)

	//cgoffset.y = CG_HEIGHT - faxle.rtire.radius + faxle.rtire.static_bpos.y + cgModifier.y;

	// @JO 8.16.00 - John is making the CG always have the same distance from the faxle.rtire.static_bpos.y
	//             - Get rid of the hardcode 0.31 and replace with a constant.
	//cgoffset.y = faxle.rtire.static_bpos.y + 0.31f + 0.75f + cgModifier.y;

	// Static total dimensions (from MTM2)

	// Note: "Static" means that each dimension is created from the initial, 
	//       static (non-moving) model that is loaded at initialization - so 
	//       moving tires will not always remain inside each dimension
	//
	//       "Total" means that each dimension includes the truck body (and 
	//       undercarriage), suspension, and tires

	truckStaticTotalLength = getTruckTotalLength(this);
	truckStaticTotalWidth  = getTruckTotalWidth(this);
	truckStaticTotalHeight = getTruckTotalHeight(this);

	// Size values

	size.x = getTruckTotalWidth(this);
	size.y = getTruckTotalHeight(this);
	size.z = getTruckTotalLength(this);

	// Manufacturer size values (for on-screen stats purposes)

	if (truckLength == 0.0f) truckLength = getTruckBodyLength(this);
	if (truckWidth == 0.0f)  truckWidth  = getTruckBodyWidth(this);
	if (truckHeight == 0.0f) truckHeight = getTruckTotalHeight(this);

	// Max/min values

	bMax.x = getTruckTotalWidth(this) * 0.5f;
	bMax.y = getTruckBodyHeight(this);
	bMax.z = getTruckTotalLength(this) * 0.5f;
	bMin.x = -getTruckTotalWidth(this) * 0.5f;
	bMin.y = -(getTruckTotalHeight(this) - getTruckBodyHeight(this));
	bMin.z = -getTruckTotalLength(this) * 0.5f;

	// Bounding box

//	bBox.empty();
//	bBox.max = bMax;
//	bBox.min = bMin;

	// Crash radius

//	tempthing  = faxle.rtire.static_bpos.z + faxle.rtire.radius;
//	tempthing *= tempthing;
//	tempthing2 = faxle.rtire.static_bpos.x + ( faxle.rtire.width * 0.5f );
//
//	tempthing2 *= tempthing2;
//	tempthing  += tempthing2;
//	crashradius = (float)sqrt( (double)tempthing );

	//@KP 3/2/00 - Nice bug fix - crash radius wasn't big enough
	crashradius = sqrt(bMax.x * bMax.x + bMax.y * bMax.y + bMax.z * bMax.z) + 0.5f;

	// Tire crash radius

	tempthing = (faxle.rtire.width * 0.5f) * (faxle.rtire.width * 0.5f)
				 + faxle.rtire.radius * faxle.rtire.radius;
	faxle.rtire.crashradius = (float)sqrt( (double)tempthing );
	tempthing = (faxle.ltire.width * 0.5f) * (faxle.ltire.width * 0.5f)
				 + faxle.ltire.radius * faxle.ltire.radius;
	faxle.ltire.crashradius = (float)sqrt( (double)tempthing );
	tempthing = (raxle.rtire.width * 0.5f) * (raxle.rtire.width * 0.5f)
				 + raxle.rtire.radius * raxle.rtire.radius;
	raxle.rtire.crashradius = (float)sqrt( (double)tempthing );
	tempthing = (raxle.ltire.width * 0.5f) * (raxle.ltire.width * 0.5f)
				 + raxle.ltire.radius * raxle.ltire.radius;
	raxle.ltire.crashradius = (float)sqrt( (double)tempthing );
}

/*

	setupDriverHeadPos - Calculate driver's head position

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupDriverHeadPos() {

	if (driverHead.initBPos.y <= 0.0f) {
		CVector pos;
		const C3DModel *model = getTruckModel(this);
		for (int i = 0; i < model->getPartCount(); i++) {
			// Look for exterior glass part
			if (stricmp(model->getPartName(i),"GLASSE") == 0) {
				// Get part min/max
				CSimpleModel *part = model->getPart(i);
				CVector min = CVector(99999,99999,99999);
				CVector max = CVector(-99999,-99999,-99999);
				part->computeSize(&min,&max);
				// Now find the leftmost and forwardmost vertex 
				// within 0.4 feet of the top of the cab
				CVector corner = CVector(99999,-99999,-99999);
				SVertex *s = part->getVertexList();
				for (int i = 0; i < part->getVertexCount(); i++, s++) {
					if (s->y > (max.y - 0.4f)) {
						if (s->x < corner.x) {
							corner.x = s->x;
							corner.y = s->y;
						}
						if (s->z > corner.z) corner.z = s->z;
					}
				}
				// Position the driver's head relative to this vertex
				driverHead.initBPos = corner + CVector(+0.7,-1.0,-1.5);
				// Exit for loop
				break;
			}
		}
	}

}

/*

	setupWhipAntennaPos - Calculate whip antenna position

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupWhipAntennaPos() {

	if (whipAntenna.bPos.y <= 0.0f) {
		CVector pos;
		const C3DModel *model = getTruckModel(this);
		for (int i = 0; i < model->getPartCount(); i++) {
			// Look for right brake light part
			if (stricmp(model->getPartName(i),"LIGHTBR") == 0) {
				// Get part min/max
				CSimpleModel *part = model->getPart(i);
				CVector min = CVector(99999,99999,99999);
				CVector max = CVector(-99999,-99999,-99999);
				part->computeSize(&min,&max);
				// Now find the closest vertex
				CVector	c = CVector(max.x,max.y,min.z);
				CVector	v = vzero;
				float	d = 99999.9;
				part->getClosestVertex(&c,&v,&d);
				// Position the whip antenna relative to this vertex
				whipAntenna.bPos = v + CVector(-0.1,+0.0,+0.1);
				// Exit for loop
				break;
			}
		}
	}

}

/*

	setupIntakePos - Calculate intake position

	NOTE: This routine references and parses through models

*/

void	CVehicle::setupIntakePos() {

	if (specialParts.intakePos.y > 0.0f) {
		// Position intake at top of snorkel
		CVector pos;
		const C3DModel *model = getTruckModel(this);
		for (int i = 0; i < model->getPartCount(); i++) {
			// Look for snorkel part
			if (stricmp(model->getPartName(i),"SNORKEL") == 0) {
				// Get part min/max
				CSimpleModel *part = model->getPart(i);
				CVector min = CVector(99999,99999,99999);
				CVector max = CVector(-99999,-99999,-99999);
				part->computeSize(&min,&max);
				// Position the intake
				specialParts.intakePos.x = max.x;
				specialParts.intakePos.y = max.y;
				specialParts.intakePos.z = min.z;
				// Exit for loop
				break;
			}
		}
	} else {
		// Position intake near center of hood
		specialParts.intakePos = (sc[3].pt + sc[4].pt) / 2.0f;
		specialParts.intakePos.y = 2.8f;
		specialParts.intakePos.z -= 2.8f;
	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Garage routines
//
/////////////////////////////////////////////////////////////////////////////

/*

	setTireCut - Set the tire cut of the vehicle.   Called from the
		     setupTrucks() routine to apply user settings to the
		     vehicle.

*/

void	CVehicle::setTireCut(int tireCut) {
	faxle.ltire.cutType = tireCut;
	faxle.rtire.cutType = tireCut;
	raxle.ltire.cutType = tireCut;
	raxle.rtire.cutType = tireCut;	
}

/*

	setSuspension - Called from the setupTrucks() routine to apply
			user settings to the vehicle.

			This uses the old MTM2 settings for suspension that
			are scaled from 0 to 2.

*/

void	CVehicle::setSuspension(float suspension) {
	float	compression = 0.5f;
	float	range = 0.4f; // 40% +/- off of center

	suspension = 1.0f - suspension;

	/* spring compression */

	if ((suspension < 0.0f) || (suspension > 1.0f)) {
		GTFO("CVehicle::setSuspension - bad value : %f",suspension);
	}

	// @JO 7.5.00 - Changed suspension code to work on gradient of 0.5 - 1.0. 1.0 is soft and 0.5 is hard.
//	compression = 1.0f - (0.5f * suspension);

	// @JO 08.20.00 - Made spring compression scale based on suspension travel.
	if (faxle.maxcompr <= raxle.maxcompr) {
		compression = (faxle.maxcompr * 0.5f) - ((0.5f - suspension) * (faxle.maxcompr * range));
//		compression = faxle.maxcompr - (faxle.maxcompr * f * 0.75f) - 0.25;
	} else {
		compression = (raxle.maxcompr * 0.5f) - ((0.5f - suspension) * (raxle.maxcompr * range));
//		compression = raxle.maxcompr - (raxle.maxcompr * f * 0.75f) - 0.25;	
	}
	

//	switch (suspension)
//	{
//		case 1:
//			compression = 0.75f;
//			break;
//
//		case 2:
//			compression = 0.5f;			
//			break;
//
//		default:
//			compression = 1.0f;
//	}
//
//	faxle.spring_rate = ((-raxle.bpos.z
//	                    / (faxle.bpos.z - raxle.bpos.z))
//	                    * (dry_weight + raxle.weight + faxle.weight)
//	                    * 0.5f) / compression;
	faxle.spring_rate = ((-raxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / compression;

	faxle.spring_rate *= fSTATIC_SPRING_COMPRESSION;

//	raxle.spring_rate = ((faxle.bpos.z
//	                    / (faxle.bpos.z - raxle.bpos.z))
//	                    * (dry_weight + raxle.weight + faxle.weight)
//	                    * 0.5f) / compression;
	raxle.spring_rate = ((faxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / compression;

	raxle.spring_rate *= rSTATIC_SPRING_COMPRESSION;

	/* suspension damping rates */

	faxle.damping_cf = 3.5f * (float)sqrt(faxle.spring_rate);
	raxle.damping_cf = 3.5f * (float)sqrt(raxle.spring_rate);

//	if (frontSuspType == eSuspTypeInd){
//		faxle.spring_rate *= 0.5F;
//		faxle.damping_cf *= 0.5F;
//	}
//
//	if (rearSuspType == eSuspTypeInd){
//		raxle.spring_rate = 0.5F;
//		raxle.damping_cf = 0.5F;
//	}

}

/*

	setTruckTransferGear - Lookup the tranfer gear ratio, given the actual
			       gear number, and set it for this vehicle	

	Called from the setupTrucks() routine to apply user settings to the
	vehicle.

*/

// Transfer gear settings

static float	transferGearArray[21] = {
	0.0,
	0.0,
	0.0,
	0.0,
	0.0,
	0.0,
	1.682,
	1.609,
	1.565,
	1.500,
	1.400,
	1.360,
	1.306,
	1.269,
	1.222,
	1.185,
	1.143,
	1.107,
	1.069,
	1.034,
	1.000
/*	1.0,
	1.034,
	1.069,
	1.107,
	1.143,
	1.185,
	1.222,
	1.269,
	1.306,
	1.36,
	1.4,
	1.5,
	1.565,
	1.609,
	1.682*/
};

void	CVehicle::setTransferGear(float transferGear) {
	float gearMultiplier = 1.0f;

	if (transferGear < 0.0f) transferGear = 0.0f;	
	if (transferGear > 1.0f) transferGear = 1.0f;

	if ((transferGear < 0.0f) || (transferGear > 1.0f)) {
		GTFO("CVehicle::setTransferGear - bad value : %f",transferGear);
	}

//	transferGear = 1.0f - transferGear;	 
	
	// @JO 08.20.00 - Increased range of final drive adjustment from 25% - 175% 
	gearMultiplier = 1.5f * (1.0f - transferGear);
	
	// Set xm.final_drive to a formula based on the input float
	// @JO 07.05.00 - Set FinalDrive based on gradient of 0 - 1.0

	xm.final_drive = xm.origFinal_drive * (0.25 + gearMultiplier);
	xm.finalRatio = xm.final_drive * xm.axle_ratio * xm.xfrLowRatio;
//	xm.final_drive = xm.origFinal_drive * (0.5 + transferGear);

	//	//xm.final_drive = transferGearArray[transferGear / 100];
	//xm.final_drive = 5.86f; // TEMPORARY HARDCODE - JOHN
}

/*

	CVehicle::setSkillLevel - Called from garage to apply settings to
				  vehicle from setupTrucks()

	skillLevel just means driving ability for Greg's old autopilot code.

*/

void	CVehicle::setSkillLevel(int n) {
	skillLevel = n;
	switch(skillLevel) {
		case 1:
			ap.decel_gain = 0.75f;
			ap.aggression = 0.75f;
			break;

		case 2:
			ap.decel_gain = 1.0f;
			ap.aggression = 1.0f;
			break;

		default:
			ap.decel_gain = 0.5f;
			ap.aggression = 0.5f;
	}
}

/*

	CVehicle::setSprings - Set the springs

	Input:  i is from 0.0 to 1.0

	NOTE: Old routine was 0,1,2.  We'll make 5 the middle value, which
	      was 1.

*/

void	CVehicle::setSprings(float f) {
	float	compression = 0.5f;
	float	range = 0.4f; // 40% +/- off of center

	f = 1.0f - f;

	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;


	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setSprings - bad value : %f",f);
	}

	// @JO 08.20.00 - Made spring compression scale based on suspension travel.
	
	if (faxle.maxcompr <= raxle.maxcompr) {
		compression = (faxle.maxcompr * 0.5f) - ((0.5f - f) * (faxle.maxcompr * range));
//		compression = faxle.maxcompr - (faxle.maxcompr * f * 0.75f) - 0.25;
	} else {
		compression = (raxle.maxcompr * 0.5f) - ((0.5f - f) * (raxle.maxcompr * range));
//		compression = raxle.maxcompr - (raxle.maxcompr * f * 0.75f) - 0.25;	
	}
//	compression = 1.0f - (0.5f * f);

//	faxle.spring_rate = ((-raxle.bpos.z
//	                    / (faxle.bpos.z - raxle.bpos.z))
//	                    * (dry_weight + raxle.weight + faxle.weight)
//	                    * 0.5f) / compression;
	faxle.spring_rate = ((-raxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / compression;

	faxle.spring_rate *= fSTATIC_SPRING_COMPRESSION;

//	raxle.spring_rate = ((faxle.bpos.z
//	                    / (faxle.bpos.z - raxle.bpos.z))
//	                    * (dry_weight + raxle.weight + faxle.weight)
//	                    * 0.5f) / compression;
	raxle.spring_rate = ((faxle.bpos.z
	                    / (faxle.bpos.z - raxle.bpos.z))
	                    * (dry_weight + raxle.weight + faxle.weight)
	                    * 0.5f) / compression;

	raxle.spring_rate *= rSTATIC_SPRING_COMPRESSION;

	/* suspension damping rates */

	faxle.damping_cf = 3.5f * (float)sqrt(faxle.spring_rate);
	raxle.damping_cf = 3.5f * (float)sqrt(raxle.spring_rate);

//	if (frontSuspType == eSuspTypeInd){
//		faxle.spring_rate *= 0.5F;
//		faxle.damping_cf *= 0.5F;
//	}
//
//	if (rearSuspType == eSuspTypeInd){
//		raxle.spring_rate *= 0.5F;
//		raxle.damping_cf *= 0.5F;
//	}

////	cgoffset.y = faxle.rtire.static_bpos.y + 0.31f + compression + cgModifier.y;
//	cgoffset.y = faxle.rtire.static_bpos.y + (0.31f + (0.50 * ((faxle.maxcompr - 1.0f) * 0.5f))) + compression + cgModifier.y;
//	cgoffset.y = faxle.rtire.static_bpos.y + faxle.maxcompr + cgModifier.y;
	cgoffset.y = faxle.rtire.static_bpos.y + compression + cgModifier.y +0.25;

}

/*

	CVehicle::setShocks - Set the shocks.

	Input: i is from 0.0 to 1.0

*/

void	CVehicle::setShocks(float f) {
	
	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;

	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setShocks - bad value : %f",f);
	}
}

/*

	CVehicle::setAutoShift - Set the autoshift flag for this vehicle.
				 Called from setupTrucks().

*/

void	CVehicle::setAutoShift(int i) {
	ap.autoShift = i;
}

/*

	CVehicle::setHandling - Setup the handling of the truck.  Called from
				setupTrucks().

*/

void	CVehicle::setHandling(float f) {

	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;
	
	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setHandling - bad value : %f",f);
	}
	
	//@JO 7/5/00 - Set Handling based on gradient of 0 - 1.0
	//0.0 = Understeer, 1.0 = Oversteer.

	faxle.rtire.CF = faxle.rtire.origCF + (faxle.rtire.origCF * origTirecfMod);
	faxle.ltire.CF = faxle.ltire.origCF + (faxle.ltire.origCF * origTirecfMod);
	raxle.rtire.CF = raxle.rtire.origCF + (raxle.rtire.origCF * origTirecfMod);
	raxle.ltire.CF = raxle.ltire.origCF + (raxle.ltire.origCF * origTirecfMod);

	faxle.rtire.CF = faxle.rtire.CF + (faxle.rtire.CF * 0.75f * f);
	faxle.ltire.CF = faxle.ltire.CF + (faxle.ltire.CF * 0.75f * f);
	faxle.rtire.initCF = faxle.rtire.CF;
	faxle.ltire.initCF = faxle.ltire.CF;
	raxle.rtire.initCF = raxle.rtire.CF;
	raxle.ltire.initCF = raxle.ltire.CF;

//	if (i == 0) {
//		faxle.axleBias = 1.0f;
//		raxle.axleBias = 1.0f;
//
//	} else if (i == 1) {
//		faxle.axleBias = 1.25f;
//		raxle.axleBias = 1.0f;
//		faxle.rtire.CF *= 1.25f;
//		faxle.rtire.initCF *= 1.25f;
//		faxle.ltire.CF *= 1.25f;
//		faxle.ltire.initCF *= 1.25f;
//	} else if (i == 2) {
//		faxle.axleBias = 1.5f;
//		raxle.axleBias = 1.0f;
//		faxle.rtire.CF *= 1.5f;
//		faxle.rtire.initCF *= 1.5f;
//		faxle.ltire.CF *= 1.5f;
//		faxle.ltire.initCF *= 1.5f;
//	}
}

/*

	CVehicle::setSuspensionTravel - Called from setupTrucks()

	Input: f is from some min value to some max value in inches

*/

void	CVehicle::setSuspensionTravel(float f) {

	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;

	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setSuspensionTravel - bad value : %f",f);
	}
}

/*

	CVehicle::setBrakeBalance - Set balance of brakes

	Input: f is from 0.0 to 1.0.   0.0 is all brakes to front, and
	       1.0 is all brakes to rear.	

*/

void	CVehicle::setBrakeBalance(float f) {

	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;
	
	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setBrakeBalance - bad value : %f",f);
	}

	brakeBalance = f;
}

/*

	CVehicle::setTorqueSplit - Set torque from front to rear.

	Input:  f is from 0.0 to 1.0.  0.0 is all torque to front, and 1.0 is
		all torque to rear.

*/

void	CVehicle::setTorqueSplit(float f) {

	if (f < 0.0f) f = 0.0f;	
	if (f > 1.0f) f = 1.0f;

	f = 1.0F - f;

	if ((f < 0.0f) || (f > 1.0f)) {
		GTFO("CVehicle::setTorqueSplit - bad value : %f",f);
	}

	faxle.torque_pct = f;
	raxle.torque_pct = (1.0f - faxle.torque_pct);
}


/////////////////////////////////////////////////////////////////////////////
//
// Sim list / display list routines
//
/////////////////////////////////////////////////////////////////////////////

int	CVehicle::simListTrivialReject(CBox *b) {

	//@MR 3/12/98 Check for ver 2.0 checkpoint box, and
	//	      skip the checkpoint box if it isn't
	//	      your vehicle we're colliding with

	if (b->boxType == BOX_CP_POST) {
		if ((this != yourTruck) && (!gNetwork->HasConnection())) {
			return 1;
		}
	}

	//@MR 3/16/98 Check for invisible post
	//	      and only allow your truck
	//	      to hit them to stop trees
	//	      from catching computer trucks

	if (b->staticName[0] == '\0') {
		if ((this != yourTruck) && (!gNetwork->HasConnection())) {
//@AB/JO 7.28.99 - We want the AI truck to always interact with collision boxes!
//			return 1;
		}
	}

	return 0;

}

// !KLUDGE! - These headers are needed for the kludged helicopter code below

#include "view.h"
#include "game.h"

void	CVehicle::addToDisplayList() {
	int	r;

	// Check if in cockpit

	if ((this == gView->vehicleCamera) && (gView->viewmode == VIEW_COCKPIT)) {
		int	lpi = localPlayerIndex;
		if (lpi < 0) lpi = 0;
		if (gRace->getMyDash(lpi) != COCKPIT_FULL) {
			wasVisible = 0;
			return;
		}
	}

	// Add to display list

	r = gDisplayList->addObject(this);

	// Check return value

	if (r == OBJECT_ON_SCREEN) {

		wasVisible = 1;

		kickUpDirt(this,&faxle.rtire,0);
		kickUpDirt(this,&faxle.ltire,0);
		kickUpDirt(this,&raxle.rtire,1);
		kickUpDirt(this,&raxle.ltire,1);

		// Check for helicopter

		if (heliTimer > 0.0) {

//			wPosHeli.cvtToPoint(&pos);
//			pos.y += 12 * 256;
//			int wh = getWaterLevel() + 10;
//			if (pos.y < wh) pos.y = wh;
//			orient.p = 0;
//			orient.b = 0;
//			orient.h = RAD2PSEUDO(psiHeli) + 0x8000;
//			max.x =  16 * 256;
//			max.y =  16 * 256;
//			max.z =  16 * 256;
//			min.x = -16 * 256;
//			min.y = -16 * 256;
//			min.z = -16 * 256;

			CVector	hp,ho;
			hp = wPosHeli;
			hp.y += 12.0;
			ho.p = 0.0;
			ho.b = 0.0;
			ho.h = psiHeli;
			CVector	min(-16,-16,-16);
			CVector	max(16,16,16);

//			if (this != yourTruck || dactylMode != DACTYL_VALUE) {
//				gDisplayList->addModel(
//					getSceneryModel("heli.bin"),
//					&hp,&ho,&max,&min
//				);
//			}

		}

	} else {

		// Vehicle is off screen, reset 
		// last position for tire tracks

		wasVisible = 0;

		faxle.rtire.oldpos.zero();
		faxle.ltire.oldpos.zero();
		raxle.rtire.oldpos.zero();
		raxle.ltire.oldpos.zero();

	}

	// !NOTE! 3.4.99 AB - This prolly ain't the best place for this code, 
	//                    but this is where it was in MTM1/2, so I'll just 
	//                    leave it here for now

	// Check if we need to change your view if you go
	// on the helicopter

	static int	helicopterMode = 0;
	static int	lastView;

	if (this == yourTruck && heliTimer > 0.0) {

		if (helicopterMode == 0) {
			helicopterMode = 1;

			lastView = gMainView->viewmode;

			if (gMainView->viewmode != VIEW_CHASE_FAR) {
				gMainView->viewmode = VIEW_CHASE_FAR;
				setNewView();
				gMainView->spoth = 0x4000;
			}

			// @FD 02/12/98 Moved to keys.c so this value would
			//              be incremented early enough for
			//              sound to know about it to use Dactyl sound
			//dactylMode++;
			//if (dactylMode > DACTYL_VALUE) {
			//	dactylMode = 0;
			//}
		}

	} else {

		if (helicopterMode) {
			helicopterMode = 0;

			if (gMainView->viewmode != lastView) {
				gMainView->viewmode = lastView;
				setNewView();
			}
		}

	}

}

/////////////////////////////////////////////////////////////////////////////
//
// Load/save routines
//
/////////////////////////////////////////////////////////////////////////////

void	CVehicle::loadStatic() {

	CInStreamFile file;

	/* Create the directory and filename */

	if (!file.open("truck",staticName,eFileModeText)) {
		// !KLUDGE! - FIXME?!?  Used to get around old MTM/MTM2 names 
		//                      in .SIT file (added with the editor) 
		//                      which may not exist in the truck pod!!
		strcpy(staticName,gRace->truckList[0].filename);
		if (!file.open("truck",staticName,eFileModeText)) {
			GTFO("Unable to open truck : %s",staticName);
		}
	}

	// Call the stream loader

	loadStaticFileStream(file);

	if (!file.ok()) {
		GTFO("Unable to load truck : %s",staticName);
	}
}

void	CVehicle::saveStatic() {

	COutStreamFile file;

	/* Create the directory and filename */

	char filename[256];
	sprintf(filename, "truck\\%s", staticName);
	if (!file.open(filename, "wt")) {
		GTFO("Unable to create truck : %s",staticName);
	}

	saveStaticFileStream(file);

	if (!file.ok()) {
		GTFO("Unable to write truck : %s",staticName);
	}
}

const int TRKFILE_VERSION = 6;

// Truck file version history:
//
// 1 .. MTM
// 2 .. MTM2
// 3 AB Added version control for MC3
// 4 AB Added make, model, class, cost, driverHead/whipAntenna pos, tire CFs, 
//            cgModifier, max_brake_force_pct, clp, cmq, cnr, susp/spring 
//            types, RGBs
// 5 AB Added truckModelYear, eng.type, eng.aspiration, eng.displacement, 
//            truckLength, truckWidth, truckHeight, truckWheelbase, 
//            truckFrontTrack, truckRearTrack, xm.xfrLowRatio, xm.type, 
//            faxle.slipDiffType, raxle.slipDiffType, stock part list
// 6 AB Added truckQuickClass, RGB color names

void	CVehicle::loadStaticFileStream(CInStream &file) {
	int	i;
	char	text[256];
	char	*p;

	// Read in the structure of the .TRK file

	truckVersion = 0;

	if (toupper(file.peek()) == 'V') {
//		file.scanf("version\n");
		file.skipLine();
		file.scanf("%d\n",&truckVersion);
	}

//	file.scanf("truckName\n");
	file.getLine(text,sizeof(text));

	// Check if an older file format

	if (truckVersion == 0) {
		if (strchr(text,'2')) {
			truckVersion = 2;
		} else {
			truckVersion = 1;
		}
	}

	// Check for invalid version.  (This would mean an old .exe)

	if (truckVersion > TRKFILE_VERSION) {
		GTFO("Invalid truck version: %d, current version is %d.  (You probably have an old .exe)",truckVersion,TRKFILE_VERSION);
	}

	// Read general info data

//	file.scanf("%s\n",truckName);
	file.getLine(text,sizeof(text));
	if (strlen(text) >= sizeof(truckName)) {
		GTFO("Truck name longer than %d characters: %s",sizeof(truckName) - 1,text);
	}
	strcpy(truckName,text);

	if (truckVersion >= 4) {
//		file.scanf("truckMake\n");
		file.skipLine();
		file.getLine(truckMake,sizeof(truckMake));
//		file.scanf("truckModel\n");
		file.skipLine();
		file.getLine(truckModel,sizeof(truckModel));
//		file.scanf("truckClass\n");
		file.skipLine();
		file.getLine(truckClass,sizeof(truckClass));
//		file.scanf("truckCost\n");
		file.skipLine();
		file.scanf("%d\n",&truckCost);
	}

	if (truckVersion >= 5) {
//		file.scanf("truckModelYear\n");
		file.skipLine();
		file.scanf("%d\n",&truckModelYear);
//		file.scanf("truckLength\n");
		file.skipLine();
		file.scanf("%f\n",&truckLength);
//		file.scanf("truckWidth\n");
		file.skipLine();
		file.scanf("%f\n",&truckWidth);
//		file.scanf("truckHeight\n");
		file.skipLine();
		file.scanf("%f\n",&truckHeight);
//		file.scanf("truckWheelbase\n");
		file.skipLine();
		file.scanf("%f\n",&truckWheelbase);
//		file.scanf("truckFrontTrack\n");
		file.skipLine();
		file.scanf("%f\n",&truckFrontTrack);
//		file.scanf("truckRearTrack\n");
		file.skipLine();
		file.scanf("%f\n",&truckRearTrack);
//		file.scanf("truckAcceleration\n");
		file.skipLine();
		file.scanf("%f\n",&truckAcceleration);
//		file.scanf("truckTopSpeed\n");
		file.skipLine();
		file.scanf("%f\n",&truckTopSpeed);
//		file.scanf("truckHandling\n");
		file.skipLine();
		file.scanf("%f\n",&truckHandling);
	}

	if (truckVersion >= 6) {
//		file.scanf("truckQuickClass\n");
		file.skipLine();
		file.scanf("%d\n",&truckQuickClass);
	}

	// Read visual data

//	file.scanf("truckModelBaseName\n");
	file.skipLine();
	file.scanf("%s\n",&truckModelBaseName);

//	file.scanf("tireModelBaseName\n");
	file.skipLine();
	file.scanf("%s\n",&tireModelBaseName);

	if (truckVersion >= 2) {
//		file.scanf("axleModelName\n");
		file.skipLine();
		file.scanf("%s\n",&axleModelName);
//		file.scanf("shockTextureName\n");
		file.skipLine();
		file.scanf("%s\n",&shockTexture.name);
//		file.scanf("barTextureName\n");
		file.skipLine();
		file.scanf("%s\n",&barTexture.name);
//		file.scanf("axlebarOffset\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&axlebarOffset.x,&axlebarOffset.y,&axlebarOffset.z);
//		file.scanf("driveshaftPos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&driveshaftPos.x,&driveshaftPos.y,&driveshaftPos.z);

		if (stricmp(axleModelName    ,"NULL.BIN") == 0) axleModelName[0]     = '\0';
		if (stricmp(shockTexture.name,"NULL.RAW") == 0) shockTexture.name[0] = '\0';
		if (stricmp(barTexture.name  ,"NULL.RAW") == 0) barTexture.name[0]   = '\0';
	} else {
		strcpy(axleModelName    ,"AXLE.BIN");
		strcpy(shockTexture.name,"SHOCK.RAW");
		strcpy(barTexture.name  ,"AXLEBAR.RAW");
	}

	if (truckVersion >= 4) {
//		file.scanf("driverHead.initBPos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&driverHead.initBPos.x,&driverHead.initBPos.y,&driverHead.initBPos.z);
//		file.scanf("whipAntenna.bPos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&whipAntenna.bPos.x,&whipAntenna.bPos.y,&whipAntenna.bPos.z);
	}

	// Read tire data

	if (truckVersion >= 3) {
//		file.scanf("faxle.rtire.static_bpos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&faxle.rtire.static_bpos.x,
			&faxle.rtire.static_bpos.y,
			&faxle.rtire.static_bpos.z
		);
//		file.scanf("faxle.ltire.static_bpos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&faxle.ltire.static_bpos.x,
			&faxle.ltire.static_bpos.y,
			&faxle.ltire.static_bpos.z
		);
//		file.scanf("raxle.rtire.static_bpos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&raxle.rtire.static_bpos.x,
			&raxle.rtire.static_bpos.y,
			&raxle.rtire.static_bpos.z
		);
//		file.scanf("raxle.ltire.static_bpos\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&raxle.ltire.static_bpos.x,
			&raxle.ltire.static_bpos.y,
			&raxle.ltire.static_bpos.z
		);
	} else {
//		file.scanf("faxle.rtire.static_bpos.x\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.rtire.static_bpos.x);
//		file.scanf("faxle.ltire.static_bpos.x\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.ltire.static_bpos.x);
//		file.scanf("raxle.rtire.static_bpos.x\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.rtire.static_bpos.x);
//		file.scanf("raxle.ltire.static_bpos.x\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.ltire.static_bpos.x);

//		file.scanf("faxle.rtire.static_bpos.y\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.rtire.static_bpos.y);
//		file.scanf("faxle.ltire.static_bpos.y\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.ltire.static_bpos.y);
//		file.scanf("raxle.rtire.static_bpos.y\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.rtire.static_bpos.y);
//		file.scanf("raxle.ltire.static_bpos.y\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.ltire.static_bpos.y);

//		file.scanf("faxle.rtire.static_bpos.z\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.rtire.static_bpos.z);
//		file.scanf("faxle.ltire.static_bpos.z\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.ltire.static_bpos.z);
//		file.scanf("raxle.rtire.static_bpos.z\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.rtire.static_bpos.z);
//		file.scanf("raxle.ltire.static_bpos.z\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.ltire.static_bpos.z);
	}

	if (truckVersion >= 3) {

		// Read additional tire data

//		file.scanf("faxle.rtire.spring_arm\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.rtire.spring_arm);
//		file.scanf("faxle.ltire.spring_arm\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.ltire.spring_arm);
//		file.scanf("raxle.rtire.spring_arm\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.rtire.spring_arm);
//		file.scanf("raxle.ltire.spring_arm\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.ltire.spring_arm);

		if (truckVersion >= 4) {
//			file.scanf("faxle.rtire.CF\n");
			file.skipLine();
			file.scanf("%f\n",&faxle.rtire.CF);
//			file.scanf("faxle.ltire.CF\n");
			file.skipLine();
			file.scanf("%f\n",&faxle.ltire.CF);
//			file.scanf("raxle.rtire.CF\n");
			file.skipLine();
			file.scanf("%f\n",&raxle.rtire.CF);
//			file.scanf("raxle.ltire.CF\n");
			file.skipLine();
			file.scanf("%f\n",&raxle.ltire.CF);
		}

		// Read axle data

//		file.scanf("faxle.maxangle\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.maxangle);
//		file.scanf("raxle.maxangle\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.maxangle);
//		file.scanf("faxle.maxcompr\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.maxcompr);
//		file.scanf("raxle.maxcompr\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.maxcompr);
//		file.scanf("faxle.spring_rate\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.spring_rate);
//		file.scanf("raxle.spring_rate\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.spring_rate);
//		file.scanf("faxle.torque_pct\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.torque_pct);
//		file.scanf("raxle.torque_pct\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.torque_pct);
//		file.scanf("faxle.axleBias\n");
		file.skipLine();
		file.scanf("%f\n",&faxle.axleBias);
//		file.scanf("raxle.axleBias\n");
		file.skipLine();
		file.scanf("%f\n",&raxle.axleBias);

		if (truckVersion >= 5) {
//			file.scanf("faxle.slipDiffType\n");
			file.skipLine();
			file.scanf("%d\n",&faxle.slipDiffType);
//			file.scanf("raxle.slipDiffType\n");
			file.skipLine();
			file.scanf("%d\n",&raxle.slipDiffType);
		}

		// Read transmission data

		char	*gearName[] = { "", "Park", "Reverse", "Neutral", 
					"1st", "2nd", "3rd", "4th", "5th", "6th" };

//		file.scanf("xm.maxGear\n");
		file.skipLine();
		file.scanf("%d\n",&xm.maxGear);

//		file.scanf("xm.gear_ratio[] - ");
//		for (i = 1; i <= xm.maxGear; i++) {
//			file.scanf("%s%c",gearName[i],(i < xm.maxGear) ? '/' : '\n');
//		}
		file.skipLine();
		for (i = 1; i <= xm.maxGear; i++) {
			file.scanf("%f\n",&xm.gear_ratio[i]);
		}

//		file.scanf("xm.gearInertia[]\n");
		file.skipLine();
		for (i = 1; i <= xm.maxGear; i++) {
			file.scanf("%f\n",&xm.gearInertia[i]);
		}

//		file.scanf("xm.final_drive\n");
		file.skipLine();
		file.scanf("%f\n",&xm.final_drive);
//		file.scanf("xm.axle_ratio\n");
		file.skipLine();
		file.scanf("%f\n",&xm.axle_ratio);
//		file.scanf("xm.pct_loss\n");
		file.skipLine();
		file.scanf("%f\n",&xm.pct_loss);

		if (truckVersion >= 5) {
//			file.scanf("xm.xfrLowRatio\n");
			file.skipLine();
			file.scanf("%f\n",&xm.xfrLowRatio);
//			file.scanf("xm.type\n");
			file.skipLine();
			file.scanf("%d\n",&xm.type);
		}

		// Read engine data

//		file.scanf("eng.maxHP\n");
		file.skipLine();
		file.scanf("%f\n",&eng.maxHP);
//		file.scanf("eng.maxHPRPM\n");
		file.skipLine();
		file.scanf("%f\n",&eng.maxHPRPM);
//		file.scanf("eng.maxTorque\n");
		file.skipLine();
		file.scanf("%f\n",&eng.maxTorque);
//		file.scanf("eng.maxTorqueRPM\n");
		file.skipLine();
		file.scanf("%f\n",&eng.maxTorqueRPM);
//		file.scanf("eng.redline\n");
		file.skipLine();
		file.scanf("%f\n",&eng.redline);
//		file.scanf("eng.redlineTimer\n");
		file.skipLine();
		file.scanf("%f\n",&eng.redlineTimer);
		if (truckVersion >= 4) {
//			file.scanf("eng.torqueTableCount\n");
			file.skipLine();
			file.scanf("%d\n",&eng.torqueTableCount);
		} else {
			eng.torqueTableCount = int((eng.redline + 499.0) / 500.0) + 1;
		}
//		file.scanf("eng.torqueTable[]\n");
		file.skipLine();
		for (i = 0; i < eng.torqueTableCount; i++) {
			file.scanf("%f\n",&eng.torqueTable[i]);
		}
//		file.scanf("eng.upshift_rpm\n");
		file.skipLine();
		file.scanf("%f\n",&eng.upshift_rpm);
//		file.scanf("eng.dnshift_rpm\n");
		file.skipLine();
		file.scanf("%f\n",&eng.dnshift_rpm);
//		file.scanf("eng.friction_cf\n");
		file.skipLine();
		file.scanf("%f\n",&eng.friction_cf);
//		file.scanf("eng.fuel_consum\n");
		file.skipLine();
		file.scanf("%f\n",&eng.fuel_consum);

		if (truckVersion >= 5) {
//			file.scanf("eng.type\n");
			file.skipLine();
			file.scanf("%d\n",&eng.type);
//			file.scanf("eng.aspiration\n");
			file.skipLine();
			file.scanf("%d\n",&eng.aspiration);
//			file.scanf("eng.displacement\n");
			file.skipLine();
			file.scanf("%f\n",&eng.displacement);
		}

		// Read fuel data

//		file.scanf("fuel.weight\n");
		file.skipLine();
		file.scanf("%f\n",&fuel.weight);
	}

	// Read scrape point data

	if (truckVersion >= 3) {
//		file.scanf("sc[].pt\n");
		file.skipLine();
	}

	for (i = 1; i <= 12; i++) {
		if (truckVersion < 3) {
//			file.scanf("Scrape point %d body axis x,y,z\n",i);
			file.skipLine();
		}
		file.scanf("%f,%f,%f\n",&sc[i].pt.x,&sc[i].pt.y,&sc[i].pt.z);
	}

	// Read non-struct performance data

	if (truckVersion >= 3) {
//		file.scanf("dry_weight\n");
		file.skipLine();
		file.scanf("%f\n",&dry_weight);
//		file.scanf("ixx,iyy,izz\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&ixx,&iyy,&izz);
//		file.scanf("refArea\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&refArea.x,&refArea.y,&refArea.z);
//		file.scanf("CL\n");
		file.skipLine();
		file.scanf("%f\n",&CL);
//		file.scanf("CD\n");
		file.skipLine();
		file.scanf("%f\n",&CD);
//		file.scanf("CY\n");
		file.skipLine();
		file.scanf("%f\n",&CY);
//		file.scanf("drive_type\n");
		file.skipLine();
		file.scanf("%d\n",&drive_type);
//		file.scanf("cgModifier\n");
		file.skipLine();
		if (truckVersion >= 4) {
			file.scanf("%f,%f,%f\n",&cgModifier.x,&cgModifier.y,&cgModifier.z);
		} else {
			file.scanf("%f\n",&cgModifier.y);
		}
//		file.scanf("steering_scaler\n");
		file.skipLine();
		file.scanf("%f\n",&steering_scaler);
//		file.scanf("brakeBalance\n");
		file.skipLine();
		file.scanf("%f\n",&brakeBalance);
	}

	if (truckVersion >= 4) {
//		file.scanf("max_brake_force_pct\n");
		file.skipLine();
		file.scanf("%f\n",&max_brake_force_pct);
//		file.scanf("clp,cmq,cnr\n");
		file.skipLine();
		file.scanf("%f,%f,%f\n",&clp,&cmq,&cnr);
//		file.scanf("frontSuspType\n");
		file.skipLine();
		file.scanf("%d\n",&frontSuspType);
//		file.scanf("rearSuspType\n");
		file.skipLine();
		file.scanf("%d\n",&rearSuspType);
//		file.scanf("frontSuspSpringType\n");
		file.skipLine();
		file.scanf("%d\n",&frontSuspSpringType);
//		file.scanf("rearSuspSpringType\n");
		file.skipLine();
		file.scanf("%d\n",&rearSuspSpringType);
	}

	// Read cockpit panel data

	if (file.peek() == 'I') {
		file.skipLine();
		file.scanf("%s\n",panelName);
		if (stricmp(panelName,"NULL") == 0) panelName[0] = '\0';
	} else {
		panelName[0] = '\0';
	}

	// Read wave file data

	if (file.peek() == 'W') {
		file.skipLine();
		file.scanf("%s\n",waveFile);
		file.scanf("%s\n",waveFile1);
		file.scanf("%s\n",waveFile2);
	} else {
		sprintf(waveFile,"default.wav");
		sprintf(waveFile1,"default.wav");
		sprintf(waveFile2,"default.wav");
	}

	// Read light data

	numLights = 0;
	memset(lightList,0,sizeof(lightList));

	if (file.peek() == 'N') {
//		file.scanf("Number of Lights\n");
		file.skipLine();
		file.scanf("%d\n",&numLights);
		if (numLights > MAX_TRUCK_LIGHTS) {
			GTFO("Too many lights on %s!  Max = %d.",truckName,MAX_TRUCK_LIGHTS);
		}
		for (int j = 0 ; j < numLights ; ++j) {
			truckLightStruct *l = &lightList[j];
//			file.scanf("Light %d type\n", j);
			file.skipLine();
			file.scanf("%d\n", &l->type);
//			file.scanf("Light %d body axis pos x,y,z (ft), bitmap radius (ft)\n", j);
			file.skipLine();
			file.scanf("%f,%f,%f,%f\n", &l->initbpos.x, &l->initbpos.y, &l->initbpos.z, &l->radius);
//			file.scanf("Light %d heading (rad), pitch (rad), heading spin speed (rad/sec)\n", j);
			file.skipLine();
			file.scanf( "%f,%f,%f\n", &l->initHeading, &l->initPitch, &l->headingSpinSpeed);
//			file.scanf("Light %d cone: length (ft), base radius (ft), rim radius (ft), texture name\n", j);
			file.skipLine();
			file.scanf("%f,%f,%f,%s\n", &l->coneLength, &l->coneBaseRadius, &l->coneRimRadius, l->coneTexture.name);
//			file.scanf("Light %d source: bitmap name\n", j);
			file.skipLine();
			file.scanf("%s\n", l->sourceTexture.name);
//			file.scanf("Light %d ms on, ms off (0 if light doesn't blink)\n", j);
			file.skipLine();
			file.scanf("%d,%d\n", &l->msOn, &l->msOff);

			if (stricmp(l->coneTexture.name  ,"NULL.RAW") == 0) l->coneTexture.name[0]   = '\0';
			if (stricmp(l->sourceTexture.name,"NULL.RAW") == 0) l->sourceTexture.name[0] = '\0';
		}
		resetTruckLights(this);
	} else {
		defaultTruckLights(this);
	}

	// Read stock part data

	numStockParts = 0;
	memset(stockPartList,0,sizeof(stockPartList));

	if (truckVersion >= 5) {
//		file.scanf("numStockParts\n");
		file.skipLine();
		file.scanf("%d\n",&numStockParts);
//		file.scanf("stockPartList[]\n");
		file.skipLine();
		if (numStockParts > MAX_TRUCK_STOCK_PARTS) {
			GTFO("Too many stock parts for %s!  Max = %d.",truckName,MAX_TRUCK_STOCK_PARTS);
		}
		for (i = 0; i < numStockParts; i++) {
			file.scanf("%s\n",text);
			int part = gRace->findPartByCode(text);
			if (part < 0) {
				GTFO("Invalid stock part for %s!  Part = %s.",truckName,text);
			}
			stockPartList[i] = part;
		}
	}

	// Read color data

	currentColor = 0;
	numColors = 0;
	memset(colorList,0,sizeof(colorList));

	if (truckVersion >= 3) {
//		file.scanf("numColors\n");
		file.skipLine();
		file.scanf("%d\n",&numColors);
//		file.scanf("colorList[]\n");
		file.skipLine();
		if (numColors > MAX_TRUCK_COLORS) {
			GTFO("Too many colors for %s!  Max = %d.",truckName,MAX_TRUCK_COLORS);
		}
		for (i = 0; i < numColors; i++) {
			truckColorStruct *c = &colorList[i];
			if (truckVersion >= 6) {
				file.scanf("%f,%f,%f,%f,%f,%f,%[^\n]\n",&c->dh,&c->ds,&c->dv,&c->r,&c->g,&c->b,text);
				if (strlen(text) >= sizeof(c->name)) {
					GTFO("Color name longer than %d characters: %s",sizeof(c->name) - 1,text);
				}
				if (stricmp(text,"NULL") != 0) {
					strcpy(c->name,text);
				}
			} else if (truckVersion >= 4) {
				file.scanf("%f,%f,%f,%f,%f,%f\n",&c->dh,&c->ds,&c->dv,&c->r,&c->g,&c->b);
			} else {
				file.scanf("%f,%f,%f\n",&c->dh,&c->ds,&c->dv);
			}
		}
	}

	//////////////////////////////////////////////////////////////////////
	//
	// Set any remaining variables that need to be initialized or adjusted
	//
	//////////////////////////////////////////////////////////////////////

	// Let's figure out the freakin' body and tire model names once, right 
	// here, instead of all over the cache, render, and File Manager code.  
	// If this seems a little complex - it's to preserve full backwards 
	// compatibility while implementing the .SMF model format  @AB 1.25.00

	char modelName[32], modelExt[32], temp[32], *ext;

	// Get high detail body name

	strcpy(modelName,truckModelBaseName);
	ext = strchr(modelName,'.');
	if (ext) *ext = '\0';
	strcat(modelName,".smf");

	if ((dosFileLength("models",modelName)) != -1) {
		strcpy(modelExt,".smf");
	} else {
		strcpy(modelExt,".bin");
	}

	strcpy(truckModelName[HIGH_DETAIL_TRUCK],truckModelBaseName);
	ext = strchr(truckModelName[HIGH_DETAIL_TRUCK],'.');
	if (ext) *ext = '\0';
	strcat(truckModelName[HIGH_DETAIL_TRUCK],modelExt);

	// Get lower detail body names, from next highest detail to lowest detail

	for (int j = MAX_TRUCK_DETAIL_LEVELS - 2; j >= 0; j--) {

		strcpy(temp,truckModelBaseName);
		ext = strchr(temp,'.');
		if (ext) *ext = '\0';

		strcpy(modelName,temp);

		if (strlen(temp) <= 7) {
			sprintf(modelName,"%s%d%s",temp,j,modelExt);
		} else {
			sprintf(modelName + 7,"%d%s",j,modelExt);
		}

		// If it exists use this name, otherwise set to higher detail body name

		if (dosFileLength("models",modelName) != -1) {
			strcpy(truckModelName[j],modelName);
		} else {
			strcpy(truckModelName[j],truckModelName[j + 1]);
		}
		
	}

	// Get tire names

	if (truckVersion >= 2) {

		if (stricmp(staticName,"bigfoot.trk") == 0 || truckVersion == 2) {

			// Get MTM2 tire names

			sprintf(tireModelNameL[HIGH_DETAIL_TIRE]  ,"%s16l.bin",tireModelBaseName);
			sprintf(tireModelNameR[HIGH_DETAIL_TIRE]  ,"%s16r.bin",tireModelBaseName);
			sprintf(tireModelNameL[MEDIUM_DETAIL_TIRE],"%s10l.bin",tireModelBaseName);
			sprintf(tireModelNameR[MEDIUM_DETAIL_TIRE],"%s10r.bin",tireModelBaseName);
			sprintf(tireModelNameL[LOW_DETAIL_TIRE]   ,"%s08l.bin",tireModelBaseName);
			sprintf(tireModelNameR[LOW_DETAIL_TIRE]   ,"%s08r.bin",tireModelBaseName);
		} else {
			strcpy(modelName,tireModelBaseName);
			strcat(modelName,"16l.smf");

			if ((dosFileLength("models",modelName)) != -1) {
				strcpy(modelExt,".smf");

				// Get LOD left and right tire names

				sprintf(tireModelNameL[HIGH_DETAIL_TIRE]  ,"%s16l%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[HIGH_DETAIL_TIRE]  ,"%s16r%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameL[MEDIUM_DETAIL_TIRE],"%s12l%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[MEDIUM_DETAIL_TIRE],"%s12r%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameL[LOW_DETAIL_TIRE]   ,"%s08l%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[LOW_DETAIL_TIRE]   ,"%s08r%s",tireModelBaseName,modelExt);
			} else {
				strcpy(modelName,tireModelBaseName);
				strcat(modelName,"l.smf");

				if ((dosFileLength("models",modelName)) != -1) {
					strcpy(modelExt,".smf");
				} else {
					strcpy(modelExt,".bin");
				}

				// Get only left and right tire names

				sprintf(tireModelNameL[HIGH_DETAIL_TIRE]  ,"%sl%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[HIGH_DETAIL_TIRE]  ,"%sr%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameL[MEDIUM_DETAIL_TIRE],"%sl%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[MEDIUM_DETAIL_TIRE],"%sr%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameL[LOW_DETAIL_TIRE]   ,"%sl%s",tireModelBaseName,modelExt);
				sprintf(tireModelNameR[LOW_DETAIL_TIRE]   ,"%sr%s",tireModelBaseName,modelExt);
			}
		}

	} else {

		strcpy(tireModelNameL[HIGH_DETAIL_TIRE]  ,tireModelBaseName);
		strcpy(tireModelNameR[HIGH_DETAIL_TIRE]  ,tireModelBaseName);
		strcpy(tireModelNameL[MEDIUM_DETAIL_TIRE],tireModelBaseName);
		strcpy(tireModelNameR[MEDIUM_DETAIL_TIRE],tireModelBaseName);
		strcpy(tireModelNameL[LOW_DETAIL_TIRE]   ,tireModelBaseName);
		strcpy(tireModelNameR[LOW_DETAIL_TIRE]   ,tireModelBaseName);

	}

	// Set manufacturer dimensions (for on-screen stats purposes)

	if (truckWheelbase == 0.0f)  truckWheelbase  = faxle.rtire.static_bpos.z - raxle.rtire.static_bpos.z;
	if (truckFrontTrack == 0.0f) truckFrontTrack = faxle.rtire.static_bpos.x - faxle.ltire.static_bpos.x;
	if (truckRearTrack == 0.0f)  truckRearTrack  = raxle.rtire.static_bpos.x - raxle.ltire.static_bpos.x;

	// Set the visual wheel z positions

	faxle_rtire_static_bpos_z_visual = faxle.rtire.static_bpos.z;
	faxle_ltire_static_bpos_z_visual = faxle.ltire.static_bpos.z;
	raxle_rtire_static_bpos_z_visual = raxle.rtire.static_bpos.z;
	raxle_ltire_static_bpos_z_visual = raxle.ltire.static_bpos.z;

	// Set the visual wheel track scalar

	visualTrackScalar = 1.05f;

	// Now, check the sim wheel z positions

	if (truckVersion <= 2) {

		float	wheelbaseDiff;

		wheelbaseDiff = (fabs(faxle.rtire.static_bpos.z) + 
				 fabs(raxle.rtire.static_bpos.z)) - 11.6;

		if (wheelbaseDiff > 0.0) {
			faxle.rtire.static_bpos.z -= wheelbaseDiff / 2.0;
			raxle.rtire.static_bpos.z += wheelbaseDiff / 2.0;
			if (faxle.rtire.static_bpos.z < 0.0) faxle.rtire.static_bpos.z = 0.0;
			if (raxle.rtire.static_bpos.z > 0.0) raxle.rtire.static_bpos.z = 0.0;
		}

		wheelbaseDiff = (fabs(faxle.ltire.static_bpos.z) + 
				 fabs(raxle.ltire.static_bpos.z)) - 11.6;

		if (wheelbaseDiff > 0.0) {
			faxle.ltire.static_bpos.z -= wheelbaseDiff / 2.0;
			raxle.ltire.static_bpos.z += wheelbaseDiff / 2.0;
			if (faxle.ltire.static_bpos.z < 0.0) faxle.ltire.static_bpos.z = 0.0;
			if (raxle.ltire.static_bpos.z > 0.0) raxle.ltire.static_bpos.z = 0.0;
		}

	}

	// Set axle positions based on wheel positions

	faxle.bpos.y = faxle.rtire.static_bpos.y;
	faxle.bpos.z = faxle.rtire.static_bpos.z;

	raxle.bpos.y = raxle.rtire.static_bpos.y;
	raxle.bpos.z = raxle.rtire.static_bpos.z;

	// Set CF init & orig values

	faxle.rtire.origCF = faxle.rtire.CF;
	faxle.rtire.initCF = faxle.rtire.CF;
	faxle.ltire.origCF = faxle.ltire.CF;
	faxle.ltire.initCF = faxle.ltire.CF;
	raxle.rtire.origCF = raxle.rtire.CF;
	raxle.rtire.initCF = raxle.rtire.CF;
	raxle.ltire.origCF = raxle.ltire.CF;
	raxle.ltire.initCF = raxle.ltire.CF;
	
	// Set spring rates

//	if (frontSuspType == eSuspTypeInd) {
//		faxle.spring_rate *= 0.5F;
//		faxle.damping_cf *= 0.5F;
//	}
//
//	if (rearSuspType == eSuspTypeInd) {
//		raxle.spring_rate *= 0.5F;
//		raxle.damping_cf *= 0.5F;
//	}

	// Set transmission variables

	xm.origFinal_drive = xm.final_drive;
	xm.finalRatio = xm.final_drive * xm.xfrLowRatio * xm.axle_ratio;
	if (truckVersion < 5 && xm.gear_ratio[8] == 0.0f) {
		// They don't have any transmission type info or a fifth gear, 
		// so we'll assume it's an automatic
		xm.type = eXmissionTypeAuto;
	}

	// Torque scalar to increase or reduce all vehicles power when read in

	for (i = 0; i < eng.torqueTableCount; i++) {
		eng.torqueTable[i] *= TORQUE_BOOST;
	}
	
	eng.maxHP *= TORQUE_BOOST;
	eng.maxTorque *= TORQUE_BOOST;

	// Set drive mode

	if (drive_type == TWO_WHEEL_DRIVE) {
		driveMode = TWO_WHEEL_DRIVE_MODE;
	} else {
		driveMode = FOUR_WHEEL_DRIVE_HIGH_MODE;
	}

	// Set driver head position to initial position since game starts in slew mode

	driverHead.bPos = driverHead.initBPos;

	// Turn on the lights, if appropriate for the weather

	headlightsOn = 0;
	if (gWeather->wouldLightsShowUp()) headlightsOn = 2;

}

void	CVehicle::saveStaticFileStream(COutStream &file) {
	int	i;
	char	text[256];

	// Write out the structure of the .TRK file

	file.printf("version\n");
	file.printf("%d\n",TRKFILE_VERSION);

	// Write general info data

	file.printf("truckName\n");
	file.printf("%s\n",truckName);

	file.printf("truckMake\n");
	file.printf("%s\n",truckMake);
	file.printf("truckModel\n");
	file.printf("%s\n",truckModel);
	file.printf("truckClass\n");
	file.printf("%s\n",truckClass);
	file.printf("truckCost\n");
	file.printf("%d\n",truckCost);
	file.printf("truckModelYear\n");
	file.printf("%d\n",truckModelYear);
	file.printf("truckLength\n");
	file.printf("%f\n",truckLength);
	file.printf("truckWidth\n");
	file.printf("%f\n",truckWidth);
	file.printf("truckHeight\n");
	file.printf("%f\n",truckHeight);
	file.printf("truckWheelbase\n");
	file.printf("%f\n",truckWheelbase);
	file.printf("truckFrontTrack\n");
	file.printf("%f\n",truckFrontTrack);
	file.printf("truckRearTrack\n");
	file.printf("%f\n",truckRearTrack);
	file.printf("truckAcceleration\n");
	file.printf("%f\n",truckAcceleration);
	file.printf("truckTopSpeed\n");
	file.printf("%f\n",truckTopSpeed);
	file.printf("truckHandling\n");
	file.printf("%f\n",truckHandling);
	file.printf("truckQuickClass\n");
	file.printf("%d\n",truckQuickClass);

	// Write visual data
	
	file.printf("truckModelBaseName\n");
	file.printf("%s\n",truckModelBaseName);
	file.printf("tireModelBaseName\n");
	file.printf("%s\n",tireModelBaseName);

	file.printf("axleModelName\n");
//	file.printf("%s\n",axleModelName);
	file.printf("%s\n",(axleModelName[0] != '\0') ? axleModelName : "NULL.BIN");
	file.printf("shockTextureName\n");
//	file.printf("%s\n",shockTexture.name);
	file.printf("%s\n",(shockTexture.name[0] != '\0') ? shockTexture.name : "NULL.RAW");
	file.printf("barTextureName\n");
//	file.printf("%s\n",barTexture.name);
	file.printf("%s\n",(barTexture.name[0] != '\0') ? barTexture.name : "NULL.RAW");
	file.printf("axlebarOffset\n");
	file.printf("%f,%f,%f\n",axlebarOffset.x,axlebarOffset.y,axlebarOffset.z);
	file.printf("driveshaftPos\n");
	file.printf("%f,%f,%f\n",driveshaftPos.x,driveshaftPos.y,driveshaftPos.z);

	file.printf("driverHead.initBPos\n");
	file.printf("%f,%f,%f\n",driverHead.initBPos.x,driverHead.initBPos.y,driverHead.initBPos.z);
	file.printf("whipAntenna.bPos\n");
	file.printf("%f,%f,%f\n",whipAntenna.bPos.x,whipAntenna.bPos.y,whipAntenna.bPos.z);

	// Write tire data

	file.printf("faxle.rtire.static_bpos\n");
	file.printf("%+f,%+f,%+f\n",
		faxle.rtire.static_bpos.x,
		faxle.rtire.static_bpos.y,
		faxle_rtire_static_bpos_z_visual//faxle.rtire.static_bpos.z
	);
	file.printf("faxle.ltire.static_bpos\n");
	file.printf("%+f,%+f,%+f\n",
		faxle.ltire.static_bpos.x,
		faxle.ltire.static_bpos.y,
		faxle_ltire_static_bpos_z_visual//faxle.ltire.static_bpos.z
	);
	file.printf("raxle.rtire.static_bpos\n");
	file.printf("%+f,%+f,%+f\n",
		raxle.rtire.static_bpos.x,
		raxle.rtire.static_bpos.y,
		raxle_rtire_static_bpos_z_visual//raxle.rtire.static_bpos.z
	);
	file.printf("raxle.ltire.static_bpos\n");
	file.printf("%+f,%+f,%+f\n",
		raxle.ltire.static_bpos.x,
		raxle.ltire.static_bpos.y,
		raxle_ltire_static_bpos_z_visual//raxle.ltire.static_bpos.z
	);

	file.printf("faxle.rtire.spring_arm\n");
	file.printf("%f\n",faxle.rtire.spring_arm);
	file.printf("faxle.ltire.spring_arm\n");
	file.printf("%f\n",faxle.ltire.spring_arm);
	file.printf("raxle.rtire.spring_arm\n");
	file.printf("%f\n",raxle.rtire.spring_arm);
	file.printf("raxle.ltire.spring_arm\n");
	file.printf("%f\n",raxle.ltire.spring_arm);

	file.printf("faxle.rtire.CF\n");
	file.printf("%f\n",faxle.rtire.CF);
	file.printf("faxle.ltire.CF\n");
	file.printf("%f\n",faxle.ltire.CF);
	file.printf("raxle.rtire.CF\n");
	file.printf("%f\n",raxle.rtire.CF);
	file.printf("raxle.ltire.CF\n");
	file.printf("%f\n",raxle.ltire.CF);

	// Write axle data

	file.printf("faxle.maxangle\n");
	file.printf("%f\n",faxle.maxangle);
	file.printf("raxle.maxangle\n");
	file.printf("%f\n",raxle.maxangle);
	file.printf("faxle.maxcompr\n");
	file.printf("%f\n",faxle.maxcompr);
	file.printf("raxle.maxcompr\n");
	file.printf("%f\n",raxle.maxcompr);
	file.printf("faxle.spring_rate\n");
	file.printf("%f\n",faxle.spring_rate);
	file.printf("raxle.spring_rate\n");
	file.printf("%f\n",raxle.spring_rate);
	file.printf("faxle.torque_pct\n");
	file.printf("%f\n",faxle.torque_pct);
	file.printf("raxle.torque_pct\n");
	file.printf("%f\n",raxle.torque_pct);
	file.printf("faxle.axleBias\n");
	file.printf("%f\n",faxle.axleBias);
	file.printf("raxle.axleBias\n");
	file.printf("%f\n",raxle.axleBias);
	file.printf("faxle.slipDiffType\n");
	file.printf("%d\n",faxle.slipDiffType);
	file.printf("raxle.slipDiffType\n");
	file.printf("%d\n",raxle.slipDiffType);

	// Write transmission data

	char	*gearName[] = { "", "Park", "Reverse", "Neutral", 
		                "1st", "2nd", "3rd", "4th", "5th", "6th" };

	file.printf("xm.maxGear\n");
	file.printf("%d\n",xm.maxGear);

	file.printf("xm.gear_ratio[] - ");
	for (i = 1; i <= xm.maxGear; i++) {
		file.printf("%s%c",gearName[i],(i < xm.maxGear) ? '/' : '\n');
	}
	for (i = 1; i <= xm.maxGear; i++) {
		file.printf("%f\n",xm.gear_ratio[i]);
	}

	file.printf("xm.gearInertia[]\n");
	for (i = 1; i <= xm.maxGear; i++) {
		file.printf("%f\n",xm.gearInertia[i]);
	}

	file.printf("xm.final_drive\n");
	file.printf("%f\n",xm.final_drive);
	file.printf("xm.axle_ratio\n");
	file.printf("%f\n",xm.axle_ratio);
	file.printf("xm.pct_loss\n");
	file.printf("%f\n",xm.pct_loss);
	file.printf("xm.xfrLowRatio\n");
	file.printf("%f\n",xm.xfrLowRatio);
	file.printf("xm.type\n");
	file.printf("%d\n",xm.type);

	// Write engine data

	file.printf("eng.maxHP\n");
	file.printf("%f\n",eng.maxHP);
	file.printf("eng.maxHPRPM\n");
	file.printf("%f\n",eng.maxHPRPM);
	file.printf("eng.maxTorque\n");
	file.printf("%f\n",eng.maxTorque);
	file.printf("eng.maxTorqueRPM\n");
	file.printf("%f\n",eng.maxTorqueRPM);
	file.printf("eng.redline\n");
	file.printf("%f\n",eng.redline);
	file.printf("eng.redlineTimer\n");
	file.printf("%f\n",eng.redlineTimer);
        file.printf("eng.torqueTableCount\n");
	file.printf("%d\n",eng.torqueTableCount);
        file.printf("eng.torqueTable[]\n");
//	for (i = 0; i < int((eng.redline + 499.0) / 500.0) + 1; i++) {
	for (i = 0; i < eng.torqueTableCount; i++) {
		file.printf("%f\n",eng.torqueTable[i]);
	}
	file.printf("eng.upshift_rpm\n");
	file.printf("%f\n",eng.upshift_rpm);
	file.printf("eng.dnshift_rpm\n");
	file.printf("%f\n",eng.dnshift_rpm);
	file.printf("eng.friction_cf\n");
	file.printf("%f\n",eng.friction_cf);
	file.printf("eng.fuel_consum\n");
	file.printf("%f\n",eng.fuel_consum);
	file.printf("eng.type\n");
	file.printf("%d\n",eng.type);
	file.printf("eng.aspiration\n");
	file.printf("%d\n",eng.aspiration);
	file.printf("eng.displacement\n");
	file.printf("%f\n",eng.displacement);

	// Write fuel data

	file.printf("fuel.weight\n");
	file.printf("%f\n",fuel.weight);

	// Write scrape point data

	file.printf("sc[].pt\n");
	for (i = 1; i <= 12; i++) {
		file.printf("%+f,%+f,%+f\n",sc[i].pt.x,sc[i].pt.y,sc[i].pt.z);
	}

	// Write non-struct performance data

	file.printf("dry_weight\n");
	file.printf("%f\n",dry_weight);
	file.printf("ixx,iyy,izz\n");
	file.printf("%f,%f,%f\n",ixx,iyy,izz);
	file.printf("refArea\n");
	file.printf("%f,%f,%f\n",refArea.x,refArea.y,refArea.z);
	file.printf("CL\n");
	file.printf("%f\n",CL);
	file.printf("CD\n");
	file.printf("%f\n",CD);
	file.printf("CY\n");
	file.printf("%f\n",CY);
	file.printf("drive_type\n");
	file.printf("%d\n",drive_type);
	file.printf("cgModifier\n");
	file.printf("%f,%f,%f\n",cgModifier.x,cgModifier.y,cgModifier.z);
	file.printf("steering_scaler\n");
	file.printf("%f\n",steering_scaler);
	file.printf("brakeBalance\n");
	file.printf("%f\n",brakeBalance);
	file.printf("max_brake_force_pct\n");
	file.printf("%f\n",max_brake_force_pct);
	file.printf("clp,cmq,cnr\n");
	file.printf("%f,%f,%f\n",clp,cmq,cnr);
	file.printf("frontSuspType\n");
	file.printf("%d\n",frontSuspType);
	file.printf("rearSuspType\n");
	file.printf("%d\n",rearSuspType);
	file.printf("frontSuspSpringType\n");
	file.printf("%d\n",frontSuspSpringType);
	file.printf("rearSuspSpringType\n");
	file.printf("%d\n",rearSuspSpringType);

	// Write cockpit panel data

//	if (strlen(panelName)) {
		file.printf("Instrument Cluster\n");
		file.printf("%s\n",(panelName[0] != '\0') ? panelName : "NULL");
//	}

	// Write wave file data

	file.printf("Wave File\n");
	file.printf("%s\n",waveFile);
	file.printf("%s\n",waveFile1);
	file.printf("%s\n",waveFile2);

	// Write light data

	file.printf("Number of Lights\n");
	file.printf("%d\n",numLights);
	for (int j = 0 ; j < numLights ; ++j) {
		truckLightStruct *l = &lightList[j];
		file.printf("Light %d type\n", j);
		file.printf("%d\n", l->type);
		file.printf("Light %d body axis pos x,y,z (ft), bitmap radius (ft)\n", j);
		file.printf("%f,%f,%f,%f\n", l->initbpos.x, l->initbpos.y, l->initbpos.z, l->radius);
		file.printf("Light %d heading (rad), pitch (rad), heading spin speed (rad/sec)\n", j);
		file.printf("%f,%f,%f\n", l->initHeading, l->initPitch, l->headingSpinSpeed);
		file.printf("Light %d cone: length (ft), base radius (ft), rim radius (ft), texture name\n", j);
		file.printf("%f,%f,%f,%s\n", l->coneLength, l->coneBaseRadius, l->coneRimRadius, (l->coneTexture.name[0] != '\0') ? l->coneTexture.name : "NULL.RAW");
		file.printf("Light %d source: bitmap name\n", j);
		file.printf("%s\n", (l->sourceTexture.name[0] != '\0') ? l->sourceTexture.name : "NULL.RAW");
		file.printf("Light %d ms on, ms off (0 if light doesn't blink)\n", j);
		file.printf("%d,%d\n", l->msOn, l->msOff);
	}

	// Write stock part data

	file.printf("numStockParts\n");
	file.printf("%d\n",numStockParts);
	file.printf("stockPartList[]\n");
	for (i = 0; i < numStockParts; i++) {
		file.printf("%s\n",gRace->partList[stockPartList[i]].code);
	}

	// Write color data

	file.printf("numColors\n");
	file.printf("%d\n",numColors);
	file.printf("colorList[]\n");
	for (i = 0; i < numColors; i++) {
		truckColorStruct *c = &colorList[i];
		file.printf("%g,%g,%g,%g,%g,%g,%s\n",c->dh,c->ds,c->dv,c->r,c->g,c->b,(c->name[0] != '\0') ? c->name : "NULL");
	}

}

void	CVehicle::loadDynamic(CInStream &file) {
	int	i;
	int	j;
	int	k;
	char	text[80];

	/* Skip separator */

	file.skipLine();

	/* Vehicle struct proper */

	// Get text string describing field

	file.getLine(text, sizeof(text));

	// If it is a body variable, read in the body, else read in the new
	// truck definition filename

	if (stricmp(text,"body") == 0) {
		file.scanf("%d\n",&body);
		staticName[0] = 0;
	} else {
		body = 0;
		file.getLine(staticName, sizeof(staticName));
	}

//	file.scanf("wPos\n");
	file.skipLine();
	file.scanf("%f,%f,%f\n",&wPos.x,&wPos.y,&wPos.z);

//	file.scanf("bvel\n");
	file.skipLine();
	file.scanf("%f,%f,%f\n",&bvel.x,&bvel.y,&bvel.z);

//	file.scanf("wOrient\n");
	file.skipLine();
	file.scanf("%f,%f,%f\n",&wOrient.p,&wOrient.b,&wOrient.h);

//	file.scanf("p,q,r\n");
	file.skipLine();
	file.scanf("%f,%f,%f\n",&p,&q,&r);

	/* Front axle */

//	file.scanf("faxle.angle,faxle.steering_angle\n");
	file.skipLine();
	file.scanf("%f,%f\n",&faxle.angle,&faxle.steering_angle);

//	file.scanf("faxle.rtire.on_gnd,faxle.ltire.on_gnd\n");
	file.skipLine();
	file.scanf("%d,%d\n",&faxle.rtire.on_gnd,&faxle.ltire.on_gnd);

	/* Rear axle */

//	file.scanf("raxle.angle,raxle.steering_angle\n");
	file.skipLine();
	file.scanf("%f,%f\n",&raxle.angle,&raxle.steering_angle);

//	file.scanf("raxle.rtire.on_gnd,raxle.ltire.on_gnd\n");
	file.skipLine();
	file.scanf("%d,%d\n",&raxle.rtire.on_gnd,&raxle.ltire.on_gnd);

	/* Transmission */

//	file.scanf("xm.gear\n");
	file.skipLine();
	file.scanf("%d\n",&xm.gear);

	/* Auto pilot */

//	file.scanf("ap.autopilot,ap.cnumber\n");
	file.skipLine();
	file.scanf("%d,%d\n",&ap.autopilot,&ap.cnumber);

//	file.scanf("ap.speed_control,ap.course_control,ap.lasterror");
	file.skipLine();
	file.scanf("%f,%f,%f\n",&ap.speed_control,&ap.course_control,&ap.lasterror);

	// Check for new autopilot course selection

	if (file.peek() == '!') {
//		file.scanf("!ap.courseToFollow\n");
		file.skipLine();
		file.scanf("%d\n",&ap.courseToFollow);
	} else {
		ap.courseToFollow = 0;
	}

	// Check for new damage code

	if (file.peek() == '@') {
//		file.scanf("@damageCode\n");
		file.skipLine();
		file.scanf("%u\n",&damageCode);
	} else {
		damageCode = 0;
	}

	// Check for new helicopter varaible section

	if (file.peek() == '$') {
		file.skipLine();
		file.scanf("%f,%f,%f,%f\n",
			&heliTimer,
			&heliTheta,
			&heliPhi,
			&heliPsi
		);
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&heliPos.x,
			&heliPos.y,
			&heliPos.z
		);
	} else {
		heliTimer = 0.0;
	}

	// Check for new timing and scoring varaible section

	if (file.peek() == '^') {
// VARIABLES
		int	dummy;
		file.skipLine();
		file.scanf("%d,%d,%d,%d,%d,%d\n",
			&ap.segments,
			&ap.laps,
			&ap.staged,
			&ap.bonusLaps,
//			&ap.finishedRace,
			&dummy,
			&ap.nextcheckpoint
		);
		file.skipLine();
		file.scanf("%f,%f,%f\n",
			&ap.totalracetime,
			&ap.fastestLap,
			&ap.dragTimer
		);

		for (j = 0; j < MAX_LAPS; j++)
		{
			file.skipLine();
			file.scanf("%f\n",&ap.lapTime[j]);
			file.skipLine();
			for (k = 0; k < MAX_CHECKPOINTS; k++)
			{
				file.scanf("%f\n",&ap.time2checkpoint[j][k]);
			}
		}
// VARIABLES
	} else {
// DEFAULTS
		resetTimingAndScoring();
// DEFAULTS
	}

	// Compute number of finished checkpoints

	ap.finishedCheckpoints = ap.laps * numcheckpoints + ap.nextcheckpoint;

	//!KLUDGE! If course number is set to zero, set it to 1, so that
	//	   it will follow correctly

	if (ap.cnumber == 0) {
		ap.cnumber = 1;
	}

}

void	CVehicle::saveDynamic(COutStream &file) {
	int	j, k;
	char	text[80];
	char	separator[80];

	/* Write separator */

	sprintf(text,"Vehicle %d of %d",number + 1,gSit->vehicleCount);
	for (j = 0; j < (40 - strlen(text)) - 1; j++) separator[j] = '-';
	separator[j] = '\0';
	file.printf("%s %s\n",text,separator);

	/* Save records from the vehicle struct proper */

	if (staticName[0] != 0) {
		writeSitComment(file, "staticName");
		file.printf("%s\n",staticName);
	} else {
		file.printf("body\n");
		file.printf("%d\n",body);
	}

	writeSitComment(file, "wPos");
	file.printf("%g,%g,%g\n",wPos.x,wPos.y,wPos.z);

	writeSitComment(file, "bvel");
	file.printf("%g,%g,%g\n",bvel.x,bvel.y,bvel.z);

	writeSitComment(file, "wOrient");
	file.printf("%g,%g,%g\n",wOrient.p,wOrient.b,wOrient.h);

	writeSitComment(file, "p,q,r");
	file.printf("%g,%g,%g\n",p,q,r);

	/* Front axle */

	writeSitComment(file, "faxle.angle,faxle.steering_angle");
	file.printf("%g,%g\n",faxle.angle,faxle.steering_angle);

	writeSitComment(file, "faxle.rtire.on_gnd,faxle.ltire.on_gnd");
	file.printf("%d,%d\n",faxle.rtire.on_gnd,faxle.ltire.on_gnd);

	/* Rear axle */

	writeSitComment(file, "raxle.angle,raxle.steering_angle");
	file.printf("%g,%g\n",raxle.angle,raxle.steering_angle);

	writeSitComment(file, "raxle.rtire.on_gnd,raxle.ltire.on_gnd");
	file.printf("%d,%d\n",raxle.rtire.on_gnd,raxle.ltire.on_gnd);

	/* Transmission */

	writeSitComment(file, "xm.gear");
	file.printf("%d\n",xm.gear);

	/* Auto pilot */

	writeSitComment(file, "ap.autopilot,ap.cnumber");
	file.printf("%d,%d\n",ap.autopilot,ap.cnumber);

	writeSitComment(file, "ap.speed_control,ap.course_control,ap.lasterror");
	file.printf("%g,%g,%g\n",ap.speed_control,ap.course_control,ap.lasterror);

	writeSitComment(file, "!ap.courseToFollow");
	file.printf("%d\n",ap.courseToFollow);

	// Damage

	writeSitComment(file, "@damageCode");
	file.printf("%u\n",damageCode);

	// Helicopter

	writeSitComment(file, "$heliTimer,heliTheta,heliPhi,heliPsi");
	file.printf("%g,%g,%g,%g\n",
		heliTimer,
		heliTheta,
		heliPhi,
		heliPsi
	);
	writeSitComment(file, "heliPos");
	file.printf("%g,%g,%g\n",
		heliPos.x,
		heliPos.y,
		heliPos.z
	);

	// Timing and Scoring

	if (saveTimingAndScoringFlag) {
		writeSitComment(file, "^segments,laps,staged,bonusLaps,finishedRace,nextcheckpoint");
		int	finishedRace = 0;
		file.printf("%d,%d,%d,%d,%d,%d\n",
			ap.segments,
			ap.laps,
			ap.staged,
			ap.bonusLaps,
			//ap.finishedRace,
			finishedRace,
			ap.nextcheckpoint
		);
		writeSitComment(file, "totalracetime,fastestLap,dragTimer");
		file.printf("%g,%g,%g\n",
			ap.totalracetime,
			ap.fastestLap,
			ap.dragTimer
		);
		for (j = 0; j < MAX_LAPS; j++)
		{
			writeSitComment(file, "***Lap time***");
			file.printf("%g\n",ap.lapTime[j]);
			writeSitComment(file, "*****Checkpoint times*****");
			for (k = 0; k < MAX_CHECKPOINTS; k++)
			{
				file.printf("%g\n",ap.time2checkpoint[j][k]);
			}
		}
	}

}

/*

	CVehicle::resetTimingAndScoring
	
	reset all timing and scoring variable to the
	values they should have at the start of the race

*/

void	CVehicle::resetTimingAndScoring() {
	ap.segments = 0;
	ap.laps = 0;
	ap.staged = 0;
	ap.bonusLaps = 0;
//	ap.finishedRace = 0;
	ap.nextcheckpoint = 0;
	ap.totalracetime = 0.0;
	ap.fastestLap = 0.0;
	ap.dragTimer = 0.0;
	for (int j = 0; j < MAX_LAPS; j++)
	{
		ap.lapTime[j] = 0.0;
		for (int k = 0; k < MAX_CHECKPOINTS; k++)
		{
			ap.time2checkpoint[j][k] = 0.0;
		}
	}
	ap.finishedCheckpoints = 0;
}

static void resetTireToRaceStart(tire *t) {
	t->bvel.zero();
	t->gvel.zero();
	t->bforce.zero();
	t->htUnderSurf = 0.0;
}

static void resetAxleToRaceStart(axle *a) {
	resetTireToRaceStart(&a->ltire);
	resetTireToRaceStart(&a->rtire);

	a->ltire.on_gnd = -1;
	a->rtire.on_gnd = 1;

	a->steering_angle = 0.0;
	a->p = 0.0;
	a->y_bvel = 0.0;
}

/*

	CVehicle::resetToRaceStart
	
	Reset all variables to what they should be at the start of a race

*/

void	CVehicle::resetToRaceStart() {

	// Reset timing and scoring info

	resetTimingAndScoring();

	// Reset velocioties

	bvel.zero();
	p = q = r = 0.0;

	// Reset other vehicle stuff

	resetAxleToRaceStart(&faxle);
	resetAxleToRaceStart(&raxle);

	xm.gear = 4;
	xm.shift = 0;

	damageCode = 0;
}
