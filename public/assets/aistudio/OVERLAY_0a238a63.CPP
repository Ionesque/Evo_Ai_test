////////////////////////////////////////////////////////////////////////////
// overlay.cpp
//
// Purpose: Draw the onscreen overlays.
//
// Copyright 2000 Terminal Reality
//
// Programmed by: MB
////////////////////////////////////////////////////////////////////////////

#include <assert.h>
#include <ctype.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "global.h"
#include "engine.h"

#include "overlay.h"

#include "2D.h"
#include "font.h"
#include "game.h"
#include "hotlap.h"
#include "level.h"
#include "main.h"
#include "mtmfont.h"
#include "newmsg.h"
#include "race.h"
#include "simmath.h"
#include "simobj.h"
#include "smodel.h"
#include "stats.h"
#include "vehicle.h"
#include "view.h"
#include "weather.h"
#include "cockpit.h"
#include "netgame.h"
#include "profile.h"
#include "baseui.h"

extern int		finalLapTimer;
extern int		showInfoOverlay;
extern int		lapInfoTimer;
extern float		raceStartTime;
extern float		racetime;
extern int		numberOfLaps;
extern int		finalLapFlag;
extern CVehicle		*cockpitVehicle;
extern int		demoMode;
extern int		playDemoFlag;
extern float		BASE_START_TIME;
extern int		opacityValue;
extern int		invOpacityValue;
extern float		deltaTime;
extern int		gUnitFlag;

static COverlay theOverlay;
extern COverlay *gOverlay = &theOverlay;
extern int	numcheckpoints;

static C3DModel	*needleModel = 0;
static C3DModel	*finderModelRed = 0;
static C3DModel	*finderModelGreen = 0;

const int	maxTachSpeedoVertex = 200;
const int	maxTachSpeedoPoly = 60 * 3 * 2;

static int	tachVCount = 0;
static SD3DTLVertex *tachVList = 0;
static int	tachPCount = 0;
static unsigned short	tachPList[maxTachSpeedoPoly];
static int	tachDigX[20],tachDigY[20];

static int	speedoVCount = 0;
static SD3DTLVertex *speedoVList = 0;
static int	speedoPCount = 0;
static unsigned short	speedoPList[maxTachSpeedoPoly];
static int	speedoDigX[20],speedoDigY[20];

static int	needleTextureHandle;

static textureStruct	whiteTexture = { MRGL_TEXTURE,0,"BBWHITE.RAW" };
static textureStruct	tickTexture = { MRGL_TEXTURE,0,"TICK.RAW" };
static textureStruct	odomTexture = { MRGL_TEXTURE,0,"ODOM.RAW" };

static unsigned int	gaugeColor;

////////////////////////////////////////////////////////////////////////////
//
// Profiler defines
//
////////////////////////////////////////////////////////////////////////////

PROFILE_DEFINE_TAG(drawRaceInformation);
PROFILE_DEFINE_TAG(drawSpeedometer);
PROFILE_DEFINE_TAG(drawFinder);

////////////////////////////////////////////////////////////////////////////
//
// Helper code
//
////////////////////////////////////////////////////////////////////////////

static int	subvalArray[6] = {
	1,10,100,1000,10000,100000
};

static void	genDigit(char *text,int value,int numChars,char spaceChar = '0') {
	int	actChars;

	// Compute the number of characters in string

	if (value >= 10000) {
		actChars = 5;
	} else if (value >= 1000) {
		actChars = 4;
	} else if (value >= 100) {
		actChars = 3;
	} else if (value >= 10) {
		actChars = 2;
	} else {
		actChars = 1;
	}

	// Compute lead character count

	int	leadChars = numChars - actChars;

	// If too many digits are required, fill string with !!!! and bail

	if (leadChars < 0) {
		while (numChars > 0) {
			*text = '!';
			text++;
			numChars--;
		}
		*text = 0;
		return;
	}

	// Fill in leading characters

	while (leadChars > 0) {
		*text = spaceChar;
		text++;
		leadChars--;
	}

	// Find leading subtractive value

	int	subval;

	if (value >= 10000) {
		subval = 4;
	} else if (value >= 1000) {
		subval = 3;
	} else if (value >= 100) {
		subval = 2;
	} else if (value >= 10) {
		subval = 1;
	} else {
		subval = 0;
	}

	// Fill in digits

	while (actChars > 0) {
		int	sub = subvalArray[subval];
		char	dig = '0';
		while (value >= sub) {
			value -= sub;
			dig++;
		}
		*text = dig;
		text++;
		dig++;
		subval--;
		actChars--;
	}

	// End of string

	*text = 0;

}

////////////////////////////////////////////////////////////////////////////
//
// CVehicleOverlayData
//
////////////////////////////////////////////////////////////////////////////

//--------------------------------------------------------------------------
void	CVehicleOverlayData::initialize()
{
	lap                = 0;
	checkpoint         = 0;
	fastLapIndex       = 0;
	fastLap            = 0.0F;
	leadTime           = 0.0F;
	previousLeadTime   = 0.0F;
	newLapTimer        = 0.0F;
	newLapWait         = 4.0F;
	newCheckpointTimer = 0.0F;
	newCheckpointWait  = 4.0F;

}

//--------------------------------------------------------------------------
void	CVehicleOverlayData::process(float dt)
{
	// Only update if the sim is running

	if (simmode == 1)
	{
		// Decrement the display timers

		newLapTimer        -= dt;
		newCheckpointTimer -= dt;
	}

	int currentLap     = cockpitVehicle->ap.laps;
	int nextCheckpoint = cockpitVehicle->ap.nextcheckpoint;

	// Check for new lap

	if (currentLap > 0 && lap != currentLap)
	{
		lap         = currentLap;
		newLapTimer = newLapWait;
	}

	// Check for new checkpoint

	if (checkpoint != nextCheckpoint && nextCheckpoint != 0)
	{
		checkpoint         = nextCheckpoint;
		newCheckpointTimer = newCheckpointWait;
		newLapTimer        = 0.0F;
		previousLeadTime   = leadTime;
	
	}

	if (gHotLap->isEnabled() || (gRace->driverCount <= 1))
	{
		leadTime = gOverlay->getDifferenceInLapTime(vehicle);
	}
	else
	{
		leadTime = gOverlay->getLeadTime(vehicle);
	}

	// Check for any new fast laps

	if (vehicle->ap.laps >= 1)
	{
		if ((fastLap == 0) || (vehicle->ap.fastestLap < fastLap))
		{
			fastLapIndex = vehicle->ap.laps - 1;
			fastLap      = vehicle->ap.fastestLap;
		}
	}
}

////////////////////////////////////////////////////////////////////////////
//
// CPlayerOverlay
//
////////////////////////////////////////////////////////////////////////////

//--------------------------------------------------------------------------
void	CPlayerOverlay::initialize()
{
	raceInformationFlag    = 1;
	positionTimer          = 0.0F;
	positionWait           = 10.0F;

	lapsRemainingTimer.initialize();
	lapsRemainingTimer.drawTime  = 4.0F;
	lapsRemainingTimer.waitTime  = 4.0F;
	lapsRemainingTimer.drawTimer = lapsRemainingTimer.drawTime;
	lapsRemainingTimer.waitTimer = lapsRemainingTimer.waitTime;
}

//--------------------------------------------------------------------------
void	CPlayerOverlay::paint()
{
	g3D->set2DScale(1.0F);
	// Bail on painting overlays if vehicle finished race

	if (vehicleData->vehicle->finishedRace) {
		return;
	}

	int whichLocalPlayer = 0;
	if (vehicleData->vehicle->localPlayerIndex == 1) {
		whichLocalPlayer = 1;
	}
	
	raceInformationFlag = showInfoOverlay;

	// Draw the finder
	if (gRace->getMyFinder(whichLocalPlayer)) {
		drawFinder();
	}
	gSmallLCDFont->flush();

	// Reset to full window if in split screen mode

	if (gRace->isSplitScreenMode()) {
		g3D->setWindow(0,0,639,479);
	}

	// Draw the race information

	if (raceInformationFlag) {
		drawRaceInformation();
	}
	gSmallLCDFont->flush();
	
	// Draw the speedometer

	if (gRace->getMyDash(whichLocalPlayer) != COCKPIT_OFF) {
	// Setup scaling of screen
		g3D->set2DScale((float)PIXY / 480.0F);
		drawSpeedometer();
	}
	
#ifdef WINCE

	// Flush font here in split screen mode,
	// since the window gets reset and we will
	// lose player 1's info

	if (gRace->isSplitScreenMode()) {
		gSmallLCDFont->flush();
	}
#else

	// Flush the font if scaled
	gSmallLCDFont->flush();

#endif

	// Turn off scaling

	g3D->set2DScale(1.0F);

	if (BASE_START_TIME + 0.5F - racetime > 0.0F) {
		drawTimeUntilRaceStart();
		return;
	}

	// Don't draw any info in other modes

	if (PIXX < 640 || gRace->isSplitScreenMode()) {
		return;
	}

	// If this is a new lap, draw the lap information

	//if (vehicleData->newLapTimer > 0.0F) {
	//	drawLapInformation();
	//}

	// If this is a new sector, draw the sector information

	//if (vehicleData->newCheckpointTimer > 0.0F) {
	//	drawSectorInformation();
	//}

}

//--------------------------------------------------------------------------
int	CPlayerOverlay::canIDisplayInformation()
{
	int result = 0;

	CVehicle *v = vehicleData->vehicle;

	int drawingLap    = (vehicleData->newLapTimer == 1);
	int drawingSector = (vehicleData->newCheckpointTimer == 1);

	if (v->ap.laps >= 1)
	{
		float timeBetweenCheckpoint = v->ap.time2checkpoint[v->ap.laps - 1][v->ap.nextcheckpoint];

		if (timeBetweenCheckpoint > 9.0F && !drawingLap && !drawingSector)
		{
			result = 1;
		}
	}

	return result;
}

//--------------------------------------------------------------------------
void	CPlayerOverlay::process(float dt)
{
	finderTimer -= dt;

	if (vehicleData->isNewLap())
	{
		drawItem = -1;
	}

	if (canIDisplayInformation() && (drawItem < 1))
	{
		drawItem++;

		if (drawItem == 0)
		{
			lapsRemainingTimer.drawFlag  = 1;
			lapsRemainingTimer.drawTimer = lapsRemainingTimer.drawTime;
		}
	}
}

//--------------------------------------------------------------------------
void	CPlayerOverlay::drawLapsRemaining()
{
	lapsRemainingTimer.drawTimer -= float(deltaT) / 65536.0F;

	if (lapsRemainingTimer.drawTimer < 0.0F)
	{
		lapsRemainingTimer.drawFlag = 0;
	}

	float fadePercent = gOverlay->getFadePercent(lapsRemainingTimer.drawTimer, lapsRemainingTimer.drawTime, 0.5F);

	int characterHeight = gOverlay->characterHeight;
	#ifdef WINCE
	int shadeHeight     = characterHeight * 3;
	#else
	int shadeHeight     = characterHeight * 2;
	#endif
	int startY          = PIXY - 1 - shadeHeight;
	int y               = startY + characterHeight / 2;

	// Draw the shaded background

	gOverlay->drawShadeFromBottom(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));

	char text[256];
	sprintf(text, Message("%d LAPS REMAINING"), vehicleData->vehicle->getLapsRemaining());
	gOverlay->setColorWhite();
	gOverlay->drawTextC(text, PIXX / 2, y, fadePercent);
}

//--------------------------------------------------------------------------
void	CPlayerOverlay::drawStandings()
{
}

//--------------------------------------------------------------------------
void	CPlayerOverlay::drawTimeUntilRaceStart()
{
	float drawTimer = BASE_START_TIME - racetime;
	float drawTime  = BASE_START_TIME + 0.5F;
	float fadePercent = gOverlay->getFadePercent(drawTimer, drawTime, 0.5F);

	int characterHeight = gOverlay->characterHeight;
	#ifdef WINCE
	int shadeHeight     = characterHeight * 3;
	#else
	int shadeHeight     = characterHeight * 2;
	#endif
	int startY          = PIXY - 1 - shadeHeight;
	int y               = startY + characterHeight / 2;

	// Draw the shaded background

	gOverlay->drawShadeFromBottom(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));

	char text[256];
	char text2[256];
	float time = BASE_START_TIME - racetime;
	if (time < 0.0F) { time = 0.0F; }
	sprintf(text, Message("RACE STARTS IN %d"), int(time)+1);
	gOverlay->setColorWhite();
	gOverlay->drawTextC(text, PIXX / 2, y, fadePercent);
}

////--------------------------------------------------------------------------
//void	CPlayerOverlay::drawSectorInformation()
//{
//	float fadePercent = gOverlay->getFadePercent(vehicleData->newCheckpointTimer, vehicleData->newCheckpointWait, 0.5F);
//
//	int i, j;
//
//	// Driver, place, fast lap, topspeed
//
//	char text[256];
//	char text2[256];
//	char text3[256];
//
//	int characterHeight = gOverlay->characterHeight;
//	#ifdef WINCE
//	int shadeHeight     = characterHeight * 3;
//	#else
//	int shadeHeight     = characterHeight * 2;
//	#endif
//	int startY          = PIXY - 1 - shadeHeight;
//	int y               = startY + characterHeight / 2;
//
//	int column1 = gOverlay->columnOffset + 32;
//	int column2 = column1 + 115;
//	int column3 = column2 + 80;
//	int column4 = column3 + 50;
//	int column5 = column4 + 115;
//	int column6 = column5 + 55;
//
//	// Draw the shaded background
//
//	gOverlay->drawShadeFromBottom(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));
//
//	vehicleData->checkpoint = vehicleData->vehicle->ap.nextcheckpoint;
//
//	//getTimeString(text2);
//	gOverlay->setColorYellow();
//	gOverlay->drawText(Message("CHECKPOINT"), column1, y, fadePercent);
//
//	gOverlay->setColorWhite();
//	sprintf(text, Message("%d of %d"), vehicleData->vehicle->ap.nextcheckpoint, numcheckpoints);
//	gOverlay->drawText(text, column2, y, fadePercent);
//
//	gOverlay->setColorYellow();
//	gOverlay->drawText(Message("TIME"), column3, y, fadePercent);
//
//	// Draw the current lap time
//
//	gOverlay->setColorWhite();
//	gOverlay->getTimeString2(vehicleData->vehicle->getCurrentSectorTime(), text2);
//	sprintf(text, "%s", text2);
//	gOverlay->drawText(text, column4, y, fadePercent);
//
//	if ((vehicleData->vehicle->ap.laps >= 1) || (gSit->vehicleCount > 1))
//	{
//		// Get the difference in time from this lap and the fastest lap they have run yet
//
//		gOverlay->setColorYellow();
//
//		if (vehicleData->leadTime >= 0.0F)
//		{
//			gOverlay->drawText(Message("LEAD"), column5, y, fadePercent);
//		}
//		else
//		{
//			gOverlay->drawText(Message("TRAIL"), column5, y, fadePercent);
//		}
//
//		float difference         = vehicleData->leadTime;
//		float previousDifference = vehicleData->previousLeadTime;
//
//		gOverlay->getTimeString3(difference, text2);
//
//		//if (gSit->vehicleCount < 1)
//		//{
//			strcpy(text, text2);
//		//}
//		//else
//		//{
//		//	gOverlay->getTimeString3(previousDifference, text3, 1);
//		//	sprintf(text, "%s (%s)", text2, text3);
//		//}
//
//		gOverlay->setColorAqua();
//		gOverlay->drawText(text, column6, y, fadePercent);
//	}
//}

//--------------------------------------------------------------------------
void	CPlayerOverlay::drawRaceInformation()
{
	char	text[80];
	int	loop;
	int	width;
	int	leftMargin, rightMargin, topMargin, bottomMargin;
	int	highLap, lapsToGo;
	int	minutes;
	float	seconds;
	float	timeDiff;
	float	time1, time2;
	CVehicle *truck;

	int i, j;

	// Don't show this in replay mode, please!

	if (demoMode) return;

	// Don't show in attract mode

	if (attractModeFlag) return;

	// Profile me

	PROFILE_BLOCK(drawRaceInformation);

	// Setup char sizes

	int digCharX = gMediumFont->getCharWidth('0');
	int digCharY = gMediumFont->getCharHeight('0') + 2;

	// Check for split screen mode

	#ifdef WINCE
	topMargin  = 32;
	leftMargin = 24;
	#else
	topMargin  = 16;
	leftMargin = 16;
	#endif

	if (gRace->isSplitScreenMode())
	{
		if (vehicleData->vehicle->localPlayerIndex == 1)
		{
			topMargin += 240;
			gOverlay->drawText(vehicleData->vehicle->driverName,16,256 + 16);
		} else {
			gOverlay->drawText(vehicleData->vehicle->driverName,16,32);
		}

	}

	//rightMargin = leftMargin + drawTextLnth(Message("Place: 8/8 Lap: 99/99"));//(digCharX*13);
	//bottomMargin = topMargin + (digCharY*6);

	//!TEST! Check for king of the hill mode, and plot your score

	//if (
	//	(raceModeFlag == TRACK_KING) ||
	//	(raceModeFlag == TRACK_BOMB_TAG)
	//) {
	//	int	i,j;
	//	int	kingRightMargin;
	//	int	color       = gWeather->getOverlayColor();
	//	int	shadowColor = gWeather->getOverlayShadowColor();
	//	const int countdownLength = drawTextLnth(Message("Time Remaining:  00:00.00"));
	//	const int countdownLeft =  (PIXX / 2) - (countdownLength / 2);
	//	const int countdownRight = (PIXX / 2) + (countdownLength / 2);
	//
	//	kingRightMargin = leftMargin + countdownLength;
	//
	//	// Plot time remaining
	//
	//	minutes = finalLapTimer / 65536 / 60;
	//	seconds = (float)finalLapTimer / 65536.0 - (float)minutes * 60.0;
	//
	//	if (showInfoOverlay) {
	//		gSmallLCDFont->drawText(Message("Time Remaining:"),countdownLeft,topMargin+2,STATIC_GRN,shadowColor);
	//
	//		sprintf(text,"%02d:%05.2f",minutes,seconds);
	//		gSmallLCDFont->drawTextR(countdownRight,topMargin+2,STATIC_GRN,shadowColor,text);
	//	}
	//
	//	// Copy names/times
	//
	//	for (i = 0; i < gSit->vehicleCount; i++) {
	//		CVehicle *v = &gSit->vehicleList[i];
	//		strcpy(kingList[i].driverName,v->driverName);
	//		kingList[i].lapTime   = v->ap.lapTime[0];
	//		kingList[i].yourTruck = (v == yourTruck) ? 1 : 0;
	//		kingList[i].v = v;
	//	}
	//
	//	// Sort names/times
	//
	//	kingStruct	tmp;
	//
	//	for (i = 0; i < gSit->vehicleCount - 1; i++) {
	//		for (j = i + 1; j < gSit->vehicleCount; j++) {
	//			if (kingList[i].lapTime < kingList[j].lapTime) {
	//				tmp         = kingList[i];
	//				kingList[i] = kingList[j];
	//				kingList[j] = tmp;
	//			}
	//		}
	//	}
	//
	//	// Plot names/times
	//
	//	int	maxPointsLength = drawTextLnth(Message("0000"));
	//
	//	for (i = 0; i < gSit->vehicleCount; i++) {
	//		kingStruct *k = &kingList[i];
	//		int	curColor = color;
	//
	//		// Make your name be red
	//
	//		if (k->yourTruck) {
	//			curColor = STATIC_LHT_RED;
	//		}
	//
	//		// Flash the name with the bomb blue...?
	//
	//		if (raceModeFlag == TRACK_BOMB_TAG) {
	//			if (k->v->number == gRace->whosGotTheBomb) {
	//				if (gameTime & 0x4000) {
	//					curColor = STATIC_LHT_BLU;
	//				}
	//			}
	//		}
	//
	//		// Draw your stuff
	//
	//		int	y = topMargin+6+digCharY*(i+1);
	//		if (showInfoOverlay) {
	//			// display name and place (clip name)
	//			int save_PIXX = PIXX;
	//			PIXX = kingRightMargin - maxPointsLength;
	//			sprintf(text,"%s%s",placeList[i],k->driverName);
	//			gSmallLCDFont->drawText(text,leftMargin,y,curColor,shadowColor);
	//			PIXX = save_PIXX;
	//			// Now we have points
	//			sprintf(text,"%d",(int)k->lapTime);
	//			gSmallLCDFont->drawTextR(kingRightMargin,y,curColor,shadowColor,text);
	//		}
	//		//!KLUDGE! Save place in ap.place
	//		k->v->ap.place = i;
	//	}
	//
	//	return;
	//}

	if (!showInfoOverlay && lapInfoTimer <= 0.0F) return;

	int yOffset = topMargin;

	if (isRaceModeTimerBased(raceModeFlag)) {

		// !KLUDGE! I shoved it in this function and only drew it for the first player,
		// when really it should be in some global function

		if (vehicleData->vehicle->localPlayerIndex != 0) return;

		int   column1Margin = leftMargin;
		int   column2Margin = column1Margin + 60;
		int   column3Margin = column2Margin + 130;

		// Show all scores

		for (i = 1 ; i <= gSit->vehicleCount ; ++i) {
			for (j = 0 ; j < gSit->vehicleCount ; ++j) {
				CVehicle *v = &gSit->vehicleList[j];
				if (v->ap.place != i) continue;

				// Pick color to show this guy

				if (v->localPlayerIndex >= 0) {
					gOverlay->setColorYellow();
				} else {
					gOverlay->setColorWhite();
				}

				// Show his stuff

				sprintf(text, "%d.", i);
				gOverlay->drawText(text, column1Margin, yOffset);

				gOverlay->drawText(v->driverName, column2Margin, yOffset);

				sprintf(text, "%d", (int)v->ap.lapTime[0]);
				gOverlay->drawText(text, column3Margin, yOffset);
				break;

			}
			yOffset += digCharY;
		}

		// Plot time remaining
	
		int minutes = finalLapTimer / 65536 / 60;
		float seconds = (float)finalLapTimer / 65536.0 - (float)minutes * 60.0;
	
		sprintf(text,Message("Time remaining: %02d:%05.2f"),minutes,seconds);
		gOverlay->setColorYellow();
		gOverlay->drawTextR(text,PIXX-leftMargin,topMargin);
	
	} else {

		CVehicle *leader = 0;
		CVehicle *other = 0;

		int   column1Margin = 0;
		int   column2Margin = 0;

		if (gRace->isSplitScreenMode())
		{
			column2Margin = PIXX - 16;
			column1Margin = column2Margin - 190;
		}
		else
		{
			column1Margin = leftMargin;
			column2Margin = column1Margin + 190;
		}
		float milliseconds;

		CVehicle *v = vehicleData->vehicle;

		// Display the current lap time

		gOverlay->setColorYellow();
		gOverlay->drawText(Message("CURRENT"), column1Margin, yOffset);

		gOverlay->getTimeString(vehicleData->vehicle->getCurrentLapTime(), text);
		gOverlay->setColorWhite();
		gOverlay->drawTextR(text, column2Margin, yOffset);

		// Display the previous lap time

		yOffset += digCharY;
		gOverlay->setColorYellow();
		gOverlay->drawText(Message("PREVIOUS"), column1Margin, yOffset);

		int index = vehicleData->vehicle->getLapsFinished();
		if (index > 0)
		{
			index -= 1;
		}
		gOverlay->getTimeString(vehicleData->vehicle->getLapTime(index), text);
		gOverlay->setColorWhite();
		gOverlay->drawTextR(text, column2Margin, yOffset);

		// Display the fastest lap time so far this race

		if (!gRace->isSplitScreenMode())
		{
			yOffset += digCharY;
			gOverlay->setColorYellow();
			gOverlay->drawText(Message("FASTEST"), column1Margin, yOffset);

			gOverlay->getTimeString(v->ap.fastestLap, text);
			gOverlay->setColorWhite();
			gOverlay->drawTextR(text, column2Margin, yOffset);
		}

		//// Display the total race time
		//
		//yOffset += digCharY;
		//gOverlay->setColorYellow();
		//gOverlay->drawText(Message("TOTAL"), column1Margin, yOffset);
		//
		//float totalTime = 0.0F;
		//
		//if (raceStartTime > 0.0F)
		//{
		//	totalTime = racetime - raceStartTime;
		//}
		//
		//gOverlay->getTimeString(totalTime, text);
		//gOverlay->setColorWhite();
		//gOverlay->drawTextR(text, column2Margin, yOffset);

		// Display the lead or trail time only if there is more than
		// one vehicle racing

		yOffset += float(digCharY) * 1.25F;
		gOverlay->setColorYellow();
		if (vehicleData->leadTime >= 0.0F)
		{
			gOverlay->drawText(Message("LEAD"), column1Margin, yOffset);
		}
		else
		{
			gOverlay->drawText(Message("TRAIL"), column1Margin, yOffset);
		}
		gOverlay->getTimeString(vehicleData->leadTime, text);
		gOverlay->setColorWhite();
		gOverlay->drawTextR(text, column2Margin, yOffset);

		// Display the current lap in the race

		yOffset += float(digCharY) * 1.25F;
		gOverlay->setColorYellow();
		gOverlay->drawText(Message("LAP"), column1Margin, yOffset);

		int lapCount = v->ap.laps + 1;
		if (lapCount > numberOfLaps) { lapCount = numberOfLaps; }
//		sprintf(text, "%2d/%2d", lapCount, numberOfLaps);
		genDigit(text,lapCount,2);
		text[2] = '/';
		genDigit(text + 3,numberOfLaps,2);
		gOverlay->setColorWhite();
		gOverlay->drawTextR(text, column2Margin, yOffset);

		// Display my current position in the race

		if (!gHotLap->isEnabled() && (gRace->driverCount > 1))
		{
			yOffset += digCharY;

			gOverlay->setColorYellow();
			gOverlay->drawText(Message("PLACE"), column1Margin, yOffset);

//			sprintf(text, "%2d/%2d", v->ap.place, gSit->vehicleCount);
			genDigit(text,v->ap.place,2);
			text[2] = '/';
			genDigit(text + 3,gSit->vehicleCount,2);
			gOverlay->setColorWhite();
			gOverlay->drawTextR(text, column2Margin, yOffset);
		}

//		if (!gRace->isSplitScreenMode())
//		{
//			// Display the odometer
//
//			yOffset += digCharY;
//			gOverlay->setColorYellow();
//			gOverlay->drawText(Message("ODOMETER"), leftMargin, yOffset);
//
//			int index = vehicleData->vehicle->localPlayerIndex;
//
//			if (index >= 0)
//			{
//	//			sprintf(text, "%06.1f", gRace->getMyOdometer(index) + gRace->getMyOdometer(index));
//				float	od = gRace->getMyOdometer(index) + gRace->getMyOdometer(index);
//				int	decimal = (int)od;
//				od -= (float)decimal;
//				od *= 10.0F;
//				int	fract = (int)od;
//				genDigit(text,decimal,5);
//				text[5] = '.';
//				genDigit(text + 6,fract,1);
//			}
//			else
//			{
//				sprintf(text, "AI");
//			}
//
//			gOverlay->setColorWhite();
//			gOverlay->drawTextR(text, column2Margin, yOffset);
//		}

	}
}

////--------------------------------------------------------------------------
//void	CPlayerOverlay::drawLapInformation()
//{
//	int i, j;
//
//	float fadePercent = gOverlay->getFadePercent(vehicleData->newLapTimer, vehicleData->newLapWait, 0.5F);
//
//	// Driver, place, fast lap, topspeed
//
//	char text[256];
//	char text2[256];
//	char text3[256];
//
//	int characterHeight = gOverlay->characterHeight;
//	#ifdef WINCE
//	int shadeHeight     = characterHeight * 4;
//	#else
//	int shadeHeight     = characterHeight * 3;
//	#endif
//	int startY          = PIXY - 1 - shadeHeight;
//	int row1            = startY + characterHeight / 2;
//	int row2            = row1 + characterHeight;
//
//	int column1 = gOverlay->columnOffset + 32;
//	int column2 = column1 + 250;
//	int column3 = gOverlay->columnOffset + 640 - 90;
//
//	// Draw the shaded background
//
//	gOverlay->drawShadeFromBottom(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));
//
//	// Draw the race track
//
//	gOverlay->setColorWhite();
//	gOverlay->drawText(vehicleData->vehicle->driverName, column1, row1, fadePercent);
//	gOverlay->setColorAqua();
//	gOverlay->drawText(vehicleData->vehicle->truckName, column1, row2, fadePercent);
//
//	//// Draw the lap count
//	//
//	//setColorYellow();
//	//drawText("Position", column2, labelY, fadePercent);
//	//sprintf(text, "%d", data->getPlace());
//	//setColorWhite();
//	//drawText(text, column2, informationY, fadePercent);
//
//	int newFastLap   = 0;
//
//	if (vehicleData->fastLapIndex == vehicleData->vehicle->getLapsFinished() - 1)
//	{
//		newFastLap = 1;
//	}
//
//	// Draw the current lap
//
//	gOverlay->setColorYellow();
//	gOverlay->drawTextC("LAP", column2, row1, fadePercent);
//	sprintf(text, "%d", vehicleData->vehicle->getLapsFinished());
//	gOverlay->setColorWhite();
//	gOverlay->drawTextC(text, column2, row2, fadePercent);
//
//	// Draw the lap time
//
//	if (newFastLap)
//	{
//		gOverlay->setColorRed();
//		gOverlay->drawTextR("NEW FAST LAP TIME", column3, row1, fadePercent);
//	}
//	else
//	{
//		gOverlay->setColorYellow();
//		gOverlay->drawTextR("LAP TIME", column3, row1, fadePercent);
//	}
//
//	// Get the difference in time from this lap and the fastest lap they have run yet
//
//	float difference = vehicleData->vehicle->getLastLapTime() - vehicleData->vehicle->getFastLapTime();
//
//	gOverlay->setColorWhite();
//	gOverlay->getTimeString2(vehicleData->vehicle->getLastLapTime(), text2);
//
//	if (difference != 0)
//	{
//		gOverlay->getTimeString2(difference, text3, 1);
//		sprintf(text, "%s (%s)", text2, text3);
//	}
//	else
//	{
//		sprintf(text, "%s", text2);
//	}
//
//	gOverlay->drawTextR(text, column3, row2, fadePercent);
//
//	//// Draw the top speed
//	//
//	//setColorYellow();
//	//drawText("Top Speed", column5, labelY, fadePercent);
//	//setColorWhite();
//	//sprintf(text, "%.2f MPH", FPS2MPH(data->getTopSpeed()));
//	//drawText(text, column5, informationY, fadePercent);
//}

/*

	CPlayerOverlay::drawFinder - Draw finder in appropriate place on
				     screen, whether in full or split screen
				     mode

*/

void	CPlayerOverlay::drawFinder() {

	// Profiler

	PROFILE_BLOCK(drawFinder);

	// Compute delta vector, depending on race type, and calculate the
	// ambient light for the finder arrow

	CVector	delta;

	CVehicle *v = vehicleData->vehicle;

	if (raceModeFlag == TRACK_KING) {
		delta.x = gSit->checkpointList[0].wPos.x - v->wPos.x;
		delta.z = gSit->checkpointList[0].wPos.z - v->wPos.z;
	} else if (raceModeFlag == TRACK_BOMB_TAG) {
		if (gRace->whosGotTheBomb < 0) return;
		if (gRace->whosGotTheBomb == v->number) return;
		delta.x = gSit->vehicleList[gRace->whosGotTheBomb].wPos.x - v->wPos.x;
		delta.z = gSit->vehicleList[gRace->whosGotTheBomb].wPos.z - v->wPos.z;
	} else {
		delta.x = gSit->checkpointList[v->ap.nextcheckpoint].wPos.x - v->wPos.x;
		delta.z = gSit->checkpointList[v->ap.nextcheckpoint].wPos.z - v->wPos.z;
	}

	delta.y = 0.0F;

	// Use the arctangent function to get an angle out of this

	CVector ang = delta2Orient(delta);

	// Draw the 3D arrow

#ifdef WINCE
	CVector	arrowPos(0.0F,1.1F,2.5F);
#else
	CVector	arrowPos(0.0F,1.3F,2.5F);
#endif // WINCE

	// Check for split screen mode

	if (gRace->isSplitScreenMode())	{
		arrowPos.y *= 0.5F;
	}

	g3D->setViewPosition(vzero);
	g3D->setViewOrientation(vzero);
	g3D->setOrigin(arrowPos);
	g3D->setZoom(1.0F);

	CVector orient;

	static float heading[2] = { 0.0F, 0.0F };

	int	p;
	p = v->localPlayerIndex;

	//!KLUDGE! v->localPlayerIndex can be negative one, so we will
	//	   just bound the variable so we don't crash.  Thanks, Matt.

	if (p < 0) {
		p = 0;
	}
	if (p > 1) {
		p = 1;
	}

	float dt = float(deltaT) / 65536.0F;
	float destHeading = ang.h - v->wOrient.h;

	heading[p] += wrapPi(destHeading - heading[p]) * dt * 8.0F;

	orient.p = 0.0F;
	orient.b = 0.0F;
	orient.h = heading[p];

	g3D->instance(orient, vzero);

	float wrappedHeading = wrapPi(heading[p]);

	CSimpleModel *m;
	if ((wrappedHeading < 1.57F) && (wrappedHeading > -1.57F)) {
		m = finderModelGreen->getPart(0);
	} else {
		m = finderModelRed->getPart(0);
	}

	m->renderUnlit(0xffffff);

	g3D->instanceRestore();

	// Draw checkpoint number

	char	text[8];
	genDigit(text,v->ap.nextcheckpoint + 1,2,' ');
	{
		STVertex p;
		g3D->rotatePoint(&vzero.x,&p);
		if (p.code == 0) {
			if (PIXY > 480) {
				//p.x2d *= 480.0F / (float)PIXY;
				//p.y2d *= 480.0F / (float)PIXY;
			}
			gOverlay->setColorWhite();
			gOverlay->drawTextC(text,p.x2d - 3,p.y2d - 9,1.0F);
		}
	}

}


/*

	tick - Draw a white tick mark on the tachometer

*/

const float	tickWidth = 5.0F / 360.0F * pi;

float	tachX = 80.0F;
float	tachY = 80.0F;

static void	tick(float ang,float rad1,float rad2,unsigned int clr) {

	clr |= 0xff000000;

	// Compute points

	float	s,c;
	sinCos(&s,&c,ang - tickWidth * 0.5);
	SD3DTLVertex *v = &tachVList[tachVCount];
	SD3DTLVertex *v2 = &tachVList[tachVCount];
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 1.0F;
	v++;
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 0.0F;
	v++;
	sinCos(&s,&c,ang + tickWidth * 0.5);
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 0.0F;
	v++;
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 1.0F;
	v++;
	tachPList[tachPCount + 0] = tachVCount + 0;
	tachPList[tachPCount + 1] = tachVCount + 1;
	tachPList[tachPCount + 2] = tachVCount + 2;
	tachPList[tachPCount + 3] = tachVCount + 0;
	tachPList[tachPCount + 4] = tachVCount + 2;
	tachPList[tachPCount + 5] = tachVCount + 3;
	tachVCount += 4;
	tachPCount += 6;

	if (tachVCount > maxTachSpeedoVertex) {
		GTFO("Too many tach vertex");
	}
	if (tachPCount > maxTachSpeedoPoly) {
		GTFO("Too many tach poly");
	}

}


/*

	tick2 - Draw redline tick on tachometer

*/

static void	tick2(float ang1,float ang2,float rad1,float rad2,unsigned int clr) {

	ang1 += tickWidth * 0.5F;
	ang2 -= tickWidth * 0.5F;

	clr |= 0xff000000;

	// Compute points

	float	s,c;
	sinCos(&s,&c,ang1);
	SD3DTLVertex *v = &tachVList[tachVCount];
	SD3DTLVertex *v2 = &tachVList[tachVCount];
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 1.0F;
	v++;
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 0.0F;
	v++;
	sinCos(&s,&c,ang2);
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 0.0F;
	v++;
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 1.0F;
	v++;
	tachPList[tachPCount + 0] = tachVCount + 0;
	tachPList[tachPCount + 1] = tachVCount + 1;
	tachPList[tachPCount + 2] = tachVCount + 2;
	tachPList[tachPCount + 3] = tachVCount + 0;
	tachPList[tachPCount + 4] = tachVCount + 2;
	tachPList[tachPCount + 5] = tachVCount + 3;
	tachVCount += 4;
	tachPCount += 6;

	if (tachVCount > maxTachSpeedoVertex) {
		GTFO("Too many tach vertex");
	}
	if (tachPCount > maxTachSpeedoPoly) {
		GTFO("Too many tach poly");
	}

}


/*

	drawTach - Draw tachometer tick marks and numbers

*/

static void	drawTach(float a0,float a1,int maxRPM,int redline) {
	int	i;
	int	rpm;

	// Check if we need to gen tach model

	if (tachVCount == 0) {

		// Add marks

		for (rpm = 0; rpm <= maxRPM; rpm += 1000) {
			// Make major tick mark
			tick(a0 + (a1 - a0) * (float)rpm / (float)maxRPM,65.0F,78.0F,gaugeColor);
			// Make minor tick marks
			if (rpm < maxRPM) {
				tick(a0 + (a1 - a0) * ((float)rpm + 333.3F) / (float)maxRPM,70.0F,78.0F,gaugeColor);
				tick(a0 + (a1 - a0) * ((float)rpm + 666.6F) / (float)maxRPM,70.0F,78.0F,gaugeColor);
			}
			if (rpm < maxRPM) {
				// Make redline
				if (rpm + 250 >= redline) {
					const int clr = 0x800000;
					float	ang1 = a0 + (a1 - a0) * (float)rpm / (float)maxRPM;
					float	ang2 = a0 + (a1 - a0) * (float)(rpm + 333.3F) / (float)maxRPM;
					tick2(ang1,ang2,70.0F,78.0F,clr);
				}
				if (rpm + 500 >= redline) {
					const int clr = 0x800000;
					float	ang1 = a0 + (a1 - a0) * (float)(rpm + 333.3F) / (float)maxRPM;
					float	ang2 = a0 + (a1 - a0) * (float)(rpm + 666.3F) / (float)maxRPM;
					tick2(ang1,ang2,70.0F,78.0F,clr);
				}
				if (rpm + 750 >= redline) {
					const int clr = 0x800000;
					float	ang1 = a0 + (a1 - a0) * (float)(rpm + 666.6F) / (float)maxRPM;
					float	ang2 = a0 + (a1 - a0) * (float)(rpm + 1000.0F) / (float)maxRPM;
					tick2(ang1,ang2,70.0F,78.0F,clr);
				}
			}
		}

		// Generate digit locations

		i = 0;
		int	ht = gSmallLCDFont->getCharHeight('0') / 2;
		for (rpm = 0; rpm <= maxRPM; rpm += 1000,i++) {
			float	s,c;
			float	ang = a0 + (a1 - a0) * (float)rpm / (float)maxRPM;
			sinCos(&s,&c,ang);
			int	xp,yp;
			xp = tachX + c * 55.0F;
			yp = tachY + s * 55.0F;
			yp -= ht;
			tachDigX[i] = xp;
			tachDigY[i] = yp;
		}



	}

	// Render

	g3D->texture(&tickTexture);
	#ifndef WINCE
	g3D->enableBlend();
	#else
	g3D->disableBlend();
	#endif
	g3D->setTextureClamp(1,1);
	g3D->polyList(tachVList,tachVCount,tachPList,tachPCount / 3);
	g3D->disableBlend();

	// Draw text

	i = 0;
	for (rpm = 0; rpm <= maxRPM; rpm += 1000,i++) {
		char	text[2];
		text[0] = '0' + rpm / 1000;
		text[1] = 0;
		gOverlay->drawTextC(text,tachDigX[i], tachDigY[i],1.0F);
	}

}



/*

	tick3 - Draw a white tick mark on the speedometer

*/

static void	tick3(float ang,float rad1,float rad2,unsigned int clr) {

	clr |= 0xff000000;

	// Compute points

	float	s,c;
	sinCos(&s,&c,ang - tickWidth * 0.5);
	SD3DTLVertex *v = &speedoVList[speedoVCount];
	SD3DTLVertex *v2 = &speedoVList[speedoVCount];
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 1.0F;
	v++;
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 0.0F;
	v->v = 0.0F;
	v++;
	sinCos(&s,&c,ang + tickWidth * 0.5);
	v->x = tachX + c * rad2;
	v->y = tachY + s * rad2;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 0.0F;
	v++;
	v->x = tachX + c * rad1;
	v->y = tachY + s * rad1;
	v->z = 2.0F;
	v->w = 0.5F;
	v->bgra = clr;
	v->spec = 0;
	v->u = 1.0F;
	v->v = 1.0F;
	v++;
	speedoPList[speedoPCount + 0] = speedoVCount + 0;
	speedoPList[speedoPCount + 1] = speedoVCount + 1;
	speedoPList[speedoPCount + 2] = speedoVCount + 2;
	speedoPList[speedoPCount + 3] = speedoVCount + 0;
	speedoPList[speedoPCount + 4] = speedoVCount + 2;
	speedoPList[speedoPCount + 5] = speedoVCount + 3;
	speedoVCount += 4;
	speedoPCount += 6;

	if (speedoVCount > maxTachSpeedoVertex) {
		GTFO("Too many speedo vertex");
	}
	if (speedoPCount > maxTachSpeedoPoly) {
		GTFO("Too many speedo poly");
	}

}


/*

	drawSpeedo - Draw speedometer tick marks and numbers

*/

static void	drawSpeedo(float a0,float a1,int maxSpeed) {
	int	i;
	int	speed;

	// Set skip for MPH or KPH

	int	skip = 20;
	if (gUnitFlag != 0) {
		skip = 40; // KPH
	}

	// Check if we need to generate verticies

	if (speedoVCount == 0) {

		// Add marks

		for (speed = 0; speed <= maxSpeed; speed += skip) {
			// Make major tick mark
			tick3(a0 + (a1 - a0) * (float)speed / (float)maxSpeed,65.0F,78.0F,gaugeColor);
			// Make minor tick marks
			if (speed < maxSpeed) {
				tick3(a0 + (a1 - a0) * ((float)speed + 0.5F * skip) / (float)maxSpeed,68.0F,78.0F,gaugeColor);
			}
		}

		// Compute digit locations

		i = 0;
		int	ht = gSmallLCDFont->getCharHeight('0') / 2;
		for (speed = 0; speed <= maxSpeed; speed += skip,i++) {
			float	ang = a0 + (a1 - a0) * (float)speed / (float)maxSpeed;
			float	s,c;
			sinCos(&s,&c,ang);
			int	xp,yp;
			float	r = 55.0F;
			if (speed >= 100) {
				r = 50.0F;
			}
			xp = tachX + c * r;
			yp = tachY + s * r;
			yp -= ht;
			speedoDigX[i] = xp;
			speedoDigY[i] = yp;
		}

	}

	// Render

	g3D->texture(&tickTexture);
	#ifndef WINCE
	g3D->enableBlend();
	#else
	g3D->disableBlend();
	#endif
	g3D->setTextureClamp(1,1);
	g3D->polyList(speedoVList,speedoVCount,speedoPList,speedoPCount / 3);
	g3D->disableBlend();

	// Draw text

	i = 0;
	for (speed = 0; speed <= maxSpeed; speed += skip,i++) {
		char	text[4];
		genDigit(text,speed,3,' ');
		gOverlay->drawTextC(text,speedoDigX[i],speedoDigY[i],1.0F);
	}

}


/*

	drawOdom - Draw scrolling odometer

*/

static float	lastOdomDigit[2][10];	// Save last text

static void	drawOdom(int index) {
	int	i;

	// Add digits to list

	SD3DTLVertex *vList = (SD3DTLVertex*)g3D->getTempVertexBuffer();
	int	vCount = 0;
	unsigned short	pList[10 * 2 * 3];
	int	pCount = 0;

	char	text[32];
	double	odom = gRace->getMyOdometer(index);
	if (gUnitFlag != 0) {
		// Convert miles to km according to my HP calculator
		odom = odom * 1.60934721869;
	}
	int	odomInt = (int)odom;
	genDigit(text,odomInt,6);
	text[6] = '.';
	int	odomFract = (int)((odom - odomInt) * 10.0);
	genDigit(text + 7,odomFract,1);
	text[8] = 0;

	// Screen coords

	const float	charWidth = 10.0F;
	const float	charHeight = 15.0F;

	const float	z = 3.0F;
	const float	w = 0.333F;

	const unsigned int	clr = gaugeColor;

	float	xp,yp;
	xp = tachX - (charWidth * 8.0F) * 0.5F;
	yp = tachY + charHeight;

	const float	dt = (float)::deltaT / 65536.0F;

	// Draw them

	for (i = 0; i < 8; i++) {
		float	desiredDigit = 0.0F;
		float	actualDigit = 0.0F;
		if (i != 6) {
			desiredDigit = (float)(text[i] - '0');
			actualDigit = lastOdomDigit[index][i];
			if (actualDigit != desiredDigit) {
				actualDigit += charHeight * dt * 0.25F;
				if (actualDigit >= 10.0F) {
					actualDigit -= 10.0F;
				}
				if (actualDigit > desiredDigit) {
					actualDigit = desiredDigit;
				}
			}
			lastOdomDigit[index][i] = actualDigit;
		}

		float	tv1 = actualDigit;
		if (tv1 >= 10.0F) {
			tv1 -= 10.0F;
		}
		tv1 *= charHeight;

		SD3DTLVertex *v = &vList[vCount];
		v->x = xp;
		v->y = yp;
		v->z = z;
		v->w = w;
		v->bgra = clr;
		v->spec = 0;
		v->u = (float)i * charWidth / 256.0F;
		v->v = tv1 / 256.0F;
		v++;
		v->x = xp + charWidth;
		v->y = yp;
		v->z = z;
		v->w = w;
		v->bgra = clr;
		v->spec = 0;
		v->u = (float)(i + 1) * charWidth / 256.0F;
		v->v = tv1 / 256.0F;
		v++;
		v->x = xp;
		v->y = yp + charHeight;
		v->z = z;
		v->w = w;
		v->bgra = clr;
		v->spec = 0;
		v->u = (float)i * charWidth / 256.0F;
		v->v = (tv1 + charHeight) / 256.0F;
		v++;
		v->x = xp + charWidth;
		v->y = yp + charHeight;
		v->z = z;
		v->w = w;
		v->bgra = clr;
		v->spec = 0;
		v->u = (float)(i + 1) * charWidth / 256.0F;
		v->v = (tv1 + charHeight) / 256.0F;
		pList[pCount + 0] = vCount + 0;
		pList[pCount + 1] = vCount + 1;
		pList[pCount + 2] = vCount + 3;
		pList[pCount + 3] = vCount + 0;
		pList[pCount + 4] = vCount + 3;
		pList[pCount + 5] = vCount + 2;
		vCount += 4;
		pCount += 6;
		xp += charWidth;
	}
	pCount /= 3;

	g3D->texture(&odomTexture);
	g3D->polyList(vList,vCount,pList,pCount);

}

/*

	addMiscPoly - Add polygon icon to list of misc polys

*/

static SD3DTLVertex *miscVList;
static int	miscVCount;
static unsigned short	miscPList[10 * 3 * 2];
static int	miscPCount;

static void	addMiscPoly(float x1,float y1,float u1,float v1,float w,float h) {
	SD3DTLVertex *v = &miscVList[miscVCount];
	const float	pz = 3.0F;
	const float	pw = 0.333F;
	x1 -= 0.5F;
	y1 -= 0.5F;
	v->x = x1;
	v->y = y1;
	v->z = pz;
	v->w = pw;
	v->bgra = gaugeColor;
	v->spec = 0;
	v->u = u1 / 256.0F;
	v->v = v1 / 256.0F;
	v++;
	v->x = x1 + w;
	v->y = y1;
	v->z = pz;
	v->w = pw;
	v->bgra = gaugeColor;
	v->spec = 0;
	v->u = (u1 + w) / 256.0F;
	v->v = v1 / 256.0F;
	v++;
	v->x = x1;
	v->y = y1 + h;
	v->z = pz;
	v->w = pw;
	v->bgra = gaugeColor;
	v->spec = 0;
	v->u = u1 / 256.0F;
	v->v = (v1 + h) / 256.0F;
	v++;
	v->x = x1 + w;
	v->y = y1 + h;
	v->z = pz;
	v->w = pw;
	v->bgra = gaugeColor;
	v->spec = 0;
	v->u = (u1 + w) / 256.0F;
	v->v = (v1 + h) / 256.0F;
	miscPList[miscPCount + 0] = miscVCount + 0;
	miscPList[miscPCount + 1] = miscVCount + 1;
	miscPList[miscPCount + 2] = miscVCount + 3;
	miscPList[miscPCount + 3] = miscVCount + 0;
	miscPList[miscPCount + 4] = miscVCount + 3;
	miscPList[miscPCount + 5] = miscVCount + 2;
	miscVCount += 4;
	miscPCount += 6;
}

/*

	drawMisc - Draw gear, mph or kph, x1000/min, and 2wd/4wdl/4wdh

*/

static void	drawMisc(CVehicle *v) {

	// Add digits to list

	miscVList = (SD3DTLVertex*)g3D->getTempVertexBuffer();
	miscVCount = 0;
	miscPCount = 0;

	// Draw RPM ind

	addMiscPoly(509.0F,375.0F,180.0F,0.0F,76.0F,18.0F);

	// Draw MPH or KPH

	if (gUnitFlag == 0) {
		addMiscPoly(81.0F,375.0F,180.0F,18.0F,35.0F,18.0F);
	} else {
		addMiscPoly(81.0F,375.0F,180.0F,36.0F,35.0F,18.0F);
	}

	// Draw gear

	float	gear = 28.0F * (float)(v->xm.gear - 1);
	addMiscPoly(517.0F,417.0F,128.0F,gear,26.0F,28.0F);

	// Add drive mode

	float	dm,dw;
	if (v->driveMode == FOUR_WHEEL_DRIVE_LOW_MODE) {
		dm = 4.0F * 18.0F;
	} else if (v->driveMode == FOUR_WHEEL_DRIVE_HIGH_MODE) {
		dm = 5.0F * 18.0F;
	} else {
		dm = 3.0F * 18.0F;
	}
	addMiscPoly(546.0F,408.0F,180.0F,dm,45.0F,18.0F);

	// Render them

	g3D->enableBlend();
	g3D->polyList(miscVList,miscVCount,miscPList,miscPCount / 3);
	g3D->disableBlend();

}


/*

	CPlayerOverlay::drawSpeedometer - Draw speedometer and tachometer

	This will draw in 640x480, but scale polygons to proper res using
	2D scaling function of 3D engine.

*/

void	CPlayerOverlay::drawSpeedometer() {
	int	i,t;
	int	playerCount = 1;

	// Start profiler

	PROFILE_BLOCK(drawSpeedometer);

	// Bail less than 640x480

	if (PIXY < 480) return;

	// Setup color of gauges

	if (gWeather->getTime() != TOD_MIDDAY) {
		gaugeColor = 0xff88fc88;
		gOverlay->setColor(136,252,136);
	} else {
		gaugeColor = 0xffffffff;
		gOverlay->setColor(255,255,255);
	}

	// Check for 2 players

	if (gRace->isSplitScreenMode()) {
		playerCount = 2;
	}

	const int kHeight = gMediumFont->getCharHeight('X');

	CVehicle *v = vehicleData->vehicle;
	i = v->localPlayerIndex;

	// Check if we should plot

	if (i == 0) {
		if (gMainView->vehicleCamera != v) return;
	}
	if (i == 1) {
		if (gPIPView->vehicleCamera != v) return;
	}

	// Check for split screen mode

	if (gRace->isSplitScreenMode()) {

		// Draw simple text

		char	text[256];

		// Get char height

		float	h = gMediumFont->getCharHeight('X');

		// Print it

		float	ypos;

		if (i == 0) {
			ypos = 256.0F - 16.0F - h * 3.0F;
		} else {
			ypos = 480.0F - 32.0F - h * 3.0F;
		}

		// Dump speed and RPM

		float	mph;
		if (gUnitFlag == 0) {
			mph = FPS2MPH(v->bvel.z);
		} else {
			mph = FPS2KPH(v->bvel.z);
		}
		if (mph < 0.0F) mph = 0.0F;

		genDigit(text,(int)mph,3,' ');
		text[3] = ' ';
		if (gUnitFlag == 0) {
			text[4] = 'M';
			text[5] = 'P';
			text[6] = 'H';
		} else {
			text[4] = 'K';
			text[5] = 'P';
			text[6] = 'H';
		}
		text[7] = 0;

		gOverlay->drawTextR(text,PIXX - 32.0F,ypos);
		ypos += h;

		// RPM

		genDigit(text,v->eng.rpm,4,' ');
		text[4] = ' ';
		text[5] = 'R';
		text[6] = 'P';
		text[7] = 'M';
		text[8] = 0;
		gOverlay->drawTextR(text,PIXX - 32.0F,ypos);
		ypos += h;

		// Gear/tranny

		char	gear;
		if (v->xm.gear > 3) {
			gear = v->xm.gear - 3 + '0';
		} else if (v->xm.gear == 3) {
			gear = 'N';
		} else if (v->xm.gear == 2) {
			gear = 'R';
		} else {
			gear = 'P';
		}

		text[0] = gear;
		text[1] = ' ';
		if (v->ap.autoShift) {
			text[2] = 'A';
			text[3] = '.';
			text[4] = 'T';
			text[5] = '.';
		} else {
			text[2] = 'M';
			text[3] = '.';
			text[4] = 'T';
			text[5] = '.';
		}
		text[6] = ' ';
		if (v->driveMode == TWO_WHEEL_DRIVE_MODE) {
			text[7] = '2';
			text[8] = 'W';
			text[9] = 'D';
			text[10] = 0;
		} else {
			text[7] = '4';
			text[8] = 'W';
			text[9] = 'D';
			text[10] = ' ';
			if (v->driveMode == FOUR_WHEEL_DRIVE_HIGH_MODE) {
				text[11] = 'H';
			} else {
				text[11] = 'L';
			}
			text[12] = 0;
		}

		gOverlay->drawTextR(text,PIXX - 32.0F,ypos);

		return;
	}

	// Compute size of needle

	float	size = 160.0F;

	int	x1,y1;
	char	text[256];
	x1 = 640 - size - 16;
	y1 = 480 - size;

	float	rpm = v->eng.rpm;

	// Define opacity

	unsigned int	opacity = 0xff000000;
	if (gWeather->getTime() != TOD_MIDDAY) {
		opacity = 0x80000000;
	}

	// Compute max RPM

	int	maxRPM = v->eng.redline;
	maxRPM = maxRPM / 1000;
	maxRPM += 2;
	maxRPM *= 1000;

	const float	angMin = 0.25F * pi + pi * 0.5F;
	const float	angMax = 0.25F * pi + pi * 0.5F + pi * 3.0F / 2.0F;

	tachX = x1 + size * 0.5F;
	tachY = y1 + size * 0.5F;

	drawTach(
		angMin,
		angMax,
		maxRPM,
		v->eng.redline
	);

	tachX = 640 - tachX;

	float	maxSpeedo = 140.0F;
	if (gUnitFlag) {
		maxSpeedo = 280.0F;
	}

	drawSpeedo(
		angMin,
		angMax,
		maxSpeedo
	);

	#ifndef WINCE
	gSmallLCDFont->flush();
	#endif

	float	angle = angMin + rpm / (float)maxRPM * (angMin - angMax);

	// Compute verticies for background image at depth of 10.0 feet

	const float z = 1.5F;
	const float w = 1.0F / z;

	// Turn off blend

	g3D->disableBlend();

	// Restore to Z buffer polygon mode

	g3D->setPolyType(POLY_ZBUFFER);

	// Compute sin and cos of angle in needle

	float	s,c;
	sinCos(&s,&c,angle + pi);

	CSimpleModel *m = needleModel->getPart(0);
	SD3DLVertex *vl = (SD3DLVertex*)m->getVertexList();
	int	vc = m->getVertexCount();
	unsigned short	*fl = m->getFaceList();
	int	fc = m->getFaceCount();

	#ifndef WINCE
	g3D->texture(m->getTexture());
	#else
	g3D->selectTextureByHandle(needleTextureHandle,0);
	#endif

	SD3DTLVertex *dv = (SD3DTLVertex*)g3D->getTempVertexBuffer();

	float	centerX = x1 + size * 0.5F;
	float	centerY = y1 + size * 0.5F;

	for (i = 0; i < vc; i++) {
		dv->x = c * -vl->x + s * vl->y + centerX;
		dv->y = -s * -vl->x + c * vl->y + centerY;
		dv->z = z;
		dv->w = w;
		dv->bgra = 0xffffff;
		dv->spec = 0;
		dv->u = vl->u;
		dv->v = vl->v;
		vl++;
		dv++;
	}

	g3D->polyList((SD3DTLVertex*)g3D->getTempVertexBuffer(),vc,fl,fc);

	// Draw speedo needle

	float	mph;
	if (gUnitFlag == 0) {
		mph = FPS2MPH(v->bvel.z);
	} else {
		mph = FPS2KPH(v->bvel.z);
	}
	if (mph < 0.0F) mph = 0.0F;
	angle = angMin + mph / maxSpeedo * (angMin - angMax);
	sinCos(&s,&c,angle + pi);
	centerX = 640 - centerX;
	vl = (SD3DLVertex*)m->getVertexList();
	dv = (SD3DTLVertex*)g3D->getTempVertexBuffer();

	for (i = 0; i < vc; i++) {
		dv->x = c * -vl->x + s * vl->y + centerX;
		dv->y = -s * -vl->x + c * vl->y + centerY;
		dv->z = z;
		dv->w = w;
		dv->bgra = 0xffffff;
		dv->spec = 0;
		dv->u = vl->u;
		dv->v = vl->v;
		vl++;
		dv++;
	}

	g3D->polyList((SD3DTLVertex*)g3D->getTempVertexBuffer(),vc,fl,fc);

	drawOdom(0);

	// Draw misc stuff
	
	drawMisc(v);

//		if (!gRace->isSplitScreenMode())
//		{
//			// Draw gear on screen
//
//			char	gear;
//			if (v->xm.gear > 3) {
//				gear = v->xm.gear - 3 + '0';
//			} else if (v->xm.gear == 3) {
//				gear = 'N';
//			} else if (v->xm.gear == 2) {
//				gear = 'R';
//			} else {
//				gear = 'P';
//			}
//			text[0] = gear;
//			if (v->ap.autoShift) {
//				text[1] = 'A';
//			} else {
//				text[1] = 'M';
//			}
//			text[2] = ' ';
//			if (v->driveMode == TWO_WHEEL_DRIVE_MODE) {
//				text[3] = '2';
//				text[4] = 'H';
//			} else {
//				text[3] = '4';
//				if (v->driveMode == FOUR_WHEEL_DRIVE_HIGH_MODE) {
//					text[4] = 'H';
//				} else {
//					text[4] = 'L';
//				}
//			}
//			text[5] = 0;
//
//			gOverlay->setColorWhite();
////			gOverlay->drawTextR(text, x1 + size - 15, y1 + size - 63);
//			gOverlay->drawTextC(text, x1 + size / 2, y1 + kHeight + size / 2);
//		}
//
////		sprintf(text,"%3d MPH",(int)fabs(FPS2MPH(v->bvel.z)));
//		genDigit(text,(int)fabs(FPS2MPH(v->bvel.z)),3,' ');
//		text[3] = ' ';
//		text[4] = 'M';
//		text[5] = 'P';
//		text[6] = 'H';
//		text[7] = 0;
//
////		if (gRace->isSplitScreenMode())
////		{
//			gOverlay->setColorWhite();
////		}
////		else
////		{
////			gOverlay->setColorBlack();
////		}
////		gOverlay->drawTextR(text, x1 + size - 15, y1 + size - 37);
//		gOverlay->drawTextC(text, x1 + size / 2,y1 + kHeight * 2 + size / 2);
////	}

}

////////////////////////////////////////////////////////////////////////////
//
// COverlay
//
////////////////////////////////////////////////////////////////////////////

COverlay::COverlay() {
	needleModel = 0;
	finderModelRed = 0;
	finderModelGreen = 0;
}


/*

	COverlay::init - Initialize overlay system, alloc memory

*/

void	COverlay::init() {

	// Allocate and load up needle model

	needleModel = new C3DModel;
	if (needleModel == 0) {
		GTFO("COverlay::init - Out of memory");
	}
	needleModel->load("needle.smf");

	// Allocate and load up finder models

	finderModelRed = new C3DModel;
	if (finderModelRed == 0) {
		GTFO("COverlay::init - Out of memory");
	}
	finderModelRed->load("arrowr.smf");

	finderModelGreen = new C3DModel;
	if (finderModelGreen == 0) {
		GTFO("COverlay::init - Out of memory");
	}
	finderModelGreen->load("arrowg.smf");

	// Allocate vertex buffers

	tachVList = (SD3DTLVertex*)g3D->alloc32(maxTachSpeedoVertex);
	speedoVList = (SD3DTLVertex*)g3D->alloc32(maxTachSpeedoVertex);

}


/*

	COverlay::kill - Shutdown overlay system

*/

void	COverlay::kill() {

	// Free up memory

	if (needleModel != 0) {
		delete needleModel;
		needleModel = 0;
	}
	if (finderModelRed != 0) {
		delete finderModelRed;
		finderModelRed = 0;
	}
	if (finderModelGreen != 0) {
		delete finderModelGreen;
		finderModelGreen = 0;
	}

	g3D->free32(tachVList);
	tachVList = 0;
	g3D->free32(speedoVList);
	speedoVList = 0;

}




//--------------------------------------------------------------------------
void	COverlay::setup()
{
	setColorWhite();
	setModeSeries();

	characterHeight = gSmallLCDFont->getMaxCharHeight();
	characterWidth  = gSmallLCDFont->getMaxCharWidth();

	raceInformationWait  = BASE_START_TIME;
	raceInformationTimer = raceInformationWait;

	int i;

	for (i = 0; i < gSit->vehicleCount; i++)
	{
		vehicleList[i].initialize();
		vehicleList[i].vehicle = &gSit->vehicleList[i];
	}

	for (i = 0; i < MAX_PLAYER_COUNT; i++)
	{
		playerList[i].initialize();
	}

	trackDistance = 0;

	for (i = 0; i < numcheckpoints; i++)
	{
		int index1 = i + 0;
		int index2 = i + 1;

		if (index2 >= numcheckpoints) { index2 = 0; }

		CVector a(gSit->checkpointList[index1].wPos);
		CVector b(gSit->checkpointList[index2].wPos);

		trackDistance += distance(a, b);
	}
}


/*

	COverlay::cache - Cache textures associated with the overlay system

*/

void	COverlay::cache() {
	int	i;

	// Reset speedo and tach models

	tachVCount = 0;
	tachPCount = 0;
	speedoVCount = 0;
	speedoPCount = 0;

	// Cache model textures

	needleModel->cache();
	finderModelRed->cache();
	finderModelGreen->cache();

	CVector	min,max;
	needleModel->computeSize(&min,&max);
	needleModel->scale(60.0F / max.y);

	// Cache gauge textures if not in a replay or demo

	if (playDemoFlag == 0) {
		#ifndef WINCE
		g3D->cacheTextureAtFullSize(&odomTexture,"ODOM.RAW");
		#else
		g3D->texture(&odomTexture);
		#endif
		g3D->texture(&tickTexture);
	}

#ifdef WINCE
	g3D->texture(needleModel->getTexture());
	needleTextureHandle = g3D->getTextureHandle();
#endif

	// Cache our instance of the white texture

	g3D->texture(&whiteTexture);

}



//--------------------------------------------------------------------------
void	COverlay::paint(int playerNumber)
{
	// Don't draw overlays in replay modes

	if (playDemoFlag != 0) {
		return;
	}

	// Used for centering the text in high resolutions

	columnOffset = (PIXX - 640) / 2;

	// Draw global information at player 1's time

	if (playerNumber == 0) {

		// Draw overlay for player one

		int index = getVehicleIndex(getPlayerOne());

		playerList[0].vehicleData = &vehicleList[index];
		if (gMainView->vehicleCamera == playerList[0].vehicleData->vehicle) {
			playerList[0].paint();
		}

	}

	// Draw overlay for 2nd player

	if (playerNumber == 1) {

		// Draw overlay for player two
	
		playerList[1].vehicleData = &vehicleList[getVehicleIndex(getPlayerTwo())];
		if (gPIPView->vehicleCamera == playerList[1].vehicleData->vehicle) {
			playerList[1].paint();
		}

	}

	//// Decrement the timer
	//
	//lapInfoTimer -= deltaT;
	//
	//if (lapInfoTimer < 0)
	//{
	//	lapInfoTimer = 0;
	//}
	//
	//// if the timer just expired, check if we need to switch our camera view to the
	//// next truck in line to finish...
	//
	//if ((lapInfoTimer == 0) && (finalLapFlag))
	//{
	//
	//	findNextPersonToWin(gMainView,yourTruck);
	//}

	//char text[256];
	//
	//getTimeString(getRaceTime(), text);
	//setColorWhite();
	//drawText(text, 10, 250);
	//
	//sprintf(text, "%d", vehicleList[0].fastLapIndex);
	//setColorWhite();
	//drawText(text, 10, 270);
}

//--------------------------------------------------------------------------
void	COverlay::process(float dt)
{
	if (playDemoFlag != 0) return;

	int i;

	// Update the vehicle information

	for (i = 0; i < gSit->vehicleCount; i++)
	{
		vehicleList[i].process(dt);
	}

	// Update the player information

	for (i = 0; i < 1; i++)
	{
		playerList[i].vehicleData = &vehicleList[getVehicleIndex(getPlayer(i))];
		playerList[i].process(dt);
	}

	// Only update if the sim is running

	if (simmode == 1)
	{
		// Decrement the display timers

		raceInformationTimer -= dt;
	}
}

//--------------------------------------------------------------------------
void	COverlay::setDrawRaceInformation(int playerIndex, int oneOrZero)
{
	assert(playerIndex < MAX_PLAYER_COUNT);

	playerList[playerIndex].raceInformationFlag = oneOrZero;
}

//--------------------------------------------------------------------------
void	COverlay::drawTextR(const char *text, int x, int y, float opacity)
{
	g3D->setOpacity(opacity);

	CBitFont::setTrueColor(trueColorR, trueColorG, trueColorB);
	gSmallLCDFont->drawTextR(x, y, fTRUECOLOR, fNO_SHADOW, text);
}

//--------------------------------------------------------------------------
void	COverlay::drawTextC(const char *text, int x, int y, float opacity)
{
	g3D->setOpacity(opacity);

	CBitFont::setTrueColor(trueColorR, trueColorG, trueColorB);
	gSmallLCDFont->drawTextC(x, y, fTRUECOLOR, fNO_SHADOW, text);
}

//--------------------------------------------------------------------------
void	COverlay::drawTextCHV(const char *text, int x, int y, float opacity)
{
	g3D->setOpacity(opacity);

	int height = getCharacterHeight();

	CBitFont::setTrueColor(trueColorR, trueColorG, trueColorB);
	gSmallLCDFont->drawTextC(x, y - height / 2, fTRUECOLOR, fNO_SHADOW, text);
}

//--------------------------------------------------------------------------
void	COverlay::drawText(const char *text, int x, int y, float opacity)
{
	g3D->setOpacity(opacity);

	CBitFont::setTrueColor(trueColorR, trueColorG, trueColorB);
	gSmallLCDFont->drawText(text, x, y, fTRUECOLOR, fNO_SHADOW);
}

//--------------------------------------------------------------------------
int	COverlay::getTextWidth(const char *text) const
{
	return gSmallLCDFont->getTextWidth(text);
}

//--------------------------------------------------------------------------
int	COverlay::getCharacterHeight() const
{
	return characterHeight;
}

//--------------------------------------------------------------------------
int	COverlay::getCharacterWidth() const
{
	return characterWidth;
}

//--------------------------------------------------------------------------
void	COverlay::setColor(int red, int green, int blue)
{
	trueColorR = red;
	trueColorG = green;
	trueColorB = blue;
}

//--------------------------------------------------------------------------
void	COverlay::setColorBlack()
{
	trueColorR = 0;
	trueColorG = 0;
	trueColorB = 0;
}

//--------------------------------------------------------------------------
void	COverlay::setColorWhite()
{
	trueColorR = 255;
	trueColorG = 255;
	trueColorB = 255;
}

//--------------------------------------------------------------------------
void	COverlay::setColorRed()
{
	trueColorR = 255;
	trueColorG = 0;
	trueColorB = 0;
}

//--------------------------------------------------------------------------
void	COverlay::setColorGreen()
{
	trueColorR = 0;
	trueColorG = 255;
	trueColorB = 0;
}

//--------------------------------------------------------------------------
void	COverlay::setColorBlue()
{
	trueColorR = 0;
	trueColorG = 0;
	trueColorB = 255;
}

//--------------------------------------------------------------------------
void	COverlay::setColorYellow()
{
	trueColorR = 255;
	trueColorG = 255;
	trueColorB = 0;
}

//--------------------------------------------------------------------------
void	COverlay::setColorAqua()
{
	trueColorR = 0;
	trueColorG = 255;
	trueColorB = 255;
}

//--------------------------------------------------------------------------
void	COverlay::setModeFreeRun()
{
	mode = MODE_FREE_RUN;
}

//--------------------------------------------------------------------------
void	COverlay::setModeSeries()
{
	mode = MODE_SERIES;
}

//--------------------------------------------------------------------------
void	COverlay::setModeSplitScreen()
{
	mode = MODE_SPLIT_SCREEN;
}

//--------------------------------------------------------------------------
void	COverlay::setModeMultiplayer()
{
	mode = MODE_MULTIPLAYER;
}

//--------------------------------------------------------------------------
void	COverlay::getTimeString(float time, char *text, int includePlusOrMinus /* = 0 */)
{
	int minutes      = abs(int(time / 60.0F));
	int seconds      = abs(float(int(time) % 60));
	int milliseconds = abs(int((time - floor(time)) * 1000.0F));

	if (includePlusOrMinus && (time != 0.0F))
	{
		if (time > 0.0F)
		{
//			sprintf(text, "+%02d:%02d.%03d", minutes, seconds, milliseconds);
			text[0] = '+';
		}
		else
		{
//			sprintf(text, "-%02d:%02d.%03d", minutes, seconds, milliseconds);
			text[0] = '-';
		}
		genDigit(text + 1,minutes,2);
		text[3] = ':';
		genDigit(text + 4,seconds,2);
		text[6] = '.';
		genDigit(text + 7,milliseconds,3);
	}
	else
	{
//		sprintf(text, "%02d:%02d.%03d", minutes, seconds, milliseconds);
		genDigit(text,minutes,2);
		text[2] = ':';
		genDigit(text + 3,seconds,2);
		text[5] = '.';
		genDigit(text + 6,milliseconds,3);
	}
}

//--------------------------------------------------------------------------
void	COverlay::getTimeString2(float time, char *text, int includePlusOrMinus /* = 0 */)
{
	int minutes      = abs(int(time / 60.0F));
	int seconds      = abs(float(int(time) % 60));
	int milliseconds = abs(int((time - floor(time)) * 1000.0F));

	if (includePlusOrMinus && (time != 0))
	{
		if (time > 0)
		{
			sprintf(text, "+%02d:%02d.%03d", minutes, seconds, milliseconds);
		}
		else
		{
			sprintf(text, "-%02d:%02d.%03d", minutes, seconds, milliseconds);
		}
	}
	else
	{
		sprintf(text, "%02d:%02d.%03d", minutes, seconds, milliseconds);
	}
}

//--------------------------------------------------------------------------
void	COverlay::getTimeString3(float time, char *text, int includePlusOrMinus /* = 0 */)
{
	int minutes      = abs(int(time / 60.0F));
	int seconds      = abs(float(int(time) % 60));
	int milliseconds = abs(int((time - floor(time)) * 1000.0F));

	char plusOrMinus[2];

	plusOrMinus[0] = ' ';

	if (includePlusOrMinus)
	{
		if (time > 0)
		{
			plusOrMinus[0] = '+';
		}
		else if (time < 0)
		{
			plusOrMinus[0] = '-';
		}
	}

	plusOrMinus[1] = '\0';

	if(abs(minutes) >= 1)
	{
		int totalSeconds = (minutes * 60) + seconds;

		if (totalSeconds > 999)
		{
			totalSeconds = 999;
		}

		sprintf(text, "%s%d seconds", plusOrMinus, totalSeconds);
	}
	else
	{
		sprintf(text, "%s%d.%03d", plusOrMinus, seconds, milliseconds);
	}
}

///*
//
//	findNextPersonToWin - Find person most likely to win race and set
//			      camera to that person
//
//*/
//
//static void	findNextPersonToWin(CGameView *view,CVehicle *yourVehicle) {
//	int	loop;
//
//	// If you haven't finished race, don't set view
//
//	if (!yourVehicle->finishedRace) return;
//
//	// Search for next truck
//
//	CVehicle *truck = NULL;
//
//	// Switch view to next truck most likely to finish...
//
//	for (loop = 0; loop < gSit->vehicleCount; ++loop)
//	{
//		if (gSit->vehicleList[loop].ap.laps < numberOfLaps)
//		{
//			truck = &gSit->vehicleList[loop];
//			break;
//		}
//	}
//
//	if (truck != NULL)
//	{
//		for (loop = 0; loop < gSit->vehicleCount; ++loop)
//		{
//			if ((gSit->vehicleList[loop].ap.laps < numberOfLaps) &&
//				(gSit->vehicleList[loop].ap.place < (truck->ap.place)))
//			{
//				truck = &gSit->vehicleList[loop];
//				break;
//			}
//		}
//	} else {
//		truck = yourVehicle;
//	}
//
//	view->setVehicleCamera(truck);
//	view->viewmode = VIEW_RACE;
//	view->setNewView();
//}

//--------------------------------------------------------------------------
float	COverlay::getLeadTime(CVehicle *vehicle)
{
	float result = 0.0F;
	int i, j;

	// New gap time calculation method

	if (vehicle->ap.place == 1)
	{
		// I am the leader, find the vehicle in second place

		for (i = 0; i < gRace->driverCount; i++)
		{
			if (gSit->vehicleList[i].ap.place == 2)
			{
				CVehicle *v = &gSit->vehicleList[i];

				// Calculate the time it took for the opponent
				// to get to its last passed checkpoint

				int opponentLaps = v->getLapsFinished();

				float opponentTime = 0.0F;

				for (j = 0; j < opponentLaps; j++)
				{
					opponentTime += v->getLapTime(j);
				}

				int opponentCheckpoint = v->getNextCheckpoint();

				if (opponentLaps < gRace->getLapCount())
				{
					for (j = 0; j < opponentCheckpoint; j++)
					{
						opponentTime += v->ap.time2checkpoint[opponentLaps][j];
					}
				}

				// Calculate the time it took for me to get to the
				// same checkpoint

				float myTime = 0.0F;

				for (j = 0; j < opponentLaps; j++)
				{
					myTime += vehicle->getLapTime(j);
				}

				if (opponentLaps < gRace->getLapCount())
				{
					for (j = 0; j < opponentCheckpoint; j++)
					{
						myTime += vehicle->ap.time2checkpoint[opponentLaps][j];
					}
				}

				result = opponentTime - myTime;
				break;
			}
		}
	}
	else
	{
		// I am trailing, find the vehicle in front of me

		for (i = 0; i < gRace->driverCount; i++)
		{
			if (gSit->vehicleList[i].ap.place == vehicle->ap.place - 1)
			{
				CVehicle *v = &gSit->vehicleList[i];

				// Calculate the time it took for the opponent
				// to get to its last passed checkpoint

				int myLaps = vehicle->getLapsFinished();

				float opponentTime = 0.0F;

				for (j = 0; j < myLaps; j++)
				{
					opponentTime += v->getLapTime(j);
				}

				int myCheckpoint = vehicle->getNextCheckpoint();

				if (myLaps < gRace->getLapCount())
				{
					for (j = 0; j < myCheckpoint; j++)
					{
						opponentTime += v->ap.time2checkpoint[myLaps][j];
					}
				}

				// Calculate the time it took for me to get to the
				// same checkpoint

				float myTime = 0.0F;

				for (j = 0; j < myLaps; j++)
				{
					myTime += vehicle->getLapTime(j);
				}

				if (myLaps < gRace->getLapCount())
				{
					for (j = 0; j < myCheckpoint; j++)
					{
						myTime += vehicle->ap.time2checkpoint[myLaps][j];
					}
				}

				result = opponentTime - myTime;
				break;
			}
		}
	}



	//if (gSit->vehicleCount > 1)
	//{
	//	int i;
	//
	//	CVehicle *leader = NULL;
	//	CVehicle *other  = NULL;
	//
	//	// Get time off the leader, or closest car if we are the leader
	//
	//	if (vehicle->ap.place == 1)
	//	{
	//		leader = vehicle;
	//
	//		// Time from our leader truck back to the next truck
	//
	//		for (i = 0; i < gSit->vehicleCount; i++)
	//		{
	//			if (gSit->vehicleList[i].ap.place == 2)
	//			{
	//				other = &gSit->vehicleList[i];
	//				break;
	//			}
	//		}
	//	}
	//	else
	//	{
	//		other = vehicle;
	//
	//		// Time from our truck to the person in front of us
	//
	//		for (i = 0; i < gSit->vehicleCount; i++)
	//		{
	//			if (gSit->vehicleList[i].ap.place == (vehicle->ap.place - 1))
	//			{
	//				leader = &gSit->vehicleList[i];
	//				break;
	//			}
	//		}
	//	}
	//
	//	if ((leader != NULL) && (other != NULL))
	//	{
	//		// Calc time leader took to get to others position
	//
	//		float time1 = 0.0F;
	//
	//		for (i = 0; i < other->ap.nextcheckpoint; i++)
	//		{
	//			time1 += leader->ap.time2checkpoint[other->getLapsFinished()][i];
	//		}
	//
	//		// Calc time other took to get to others position
	//
	//		float time2 = 0.0F;
	//
	//		for (i = 0; i < other->ap.nextcheckpoint; i++)
	//		{
	//			time2 += other->ap.time2checkpoint[other->getLapsFinished()][i];
	//		}
	//
	//		// Figure in laps previous to others position
	//
	//		for (i = 0; i < other->getLapsFinished(); i++)
	//		{
	//			time1 += leader->getLapTime(i);
	//			time2 += other->getLapTime(i);
	//		}
	//
	//		// Compute difference in time between two trucks
	//
	//		if (vehicle->ap.place == 1)
	//		{
	//			result = time2 - time1;
	//		}
	//		else
	//		{
	//			result = time1 - time2;
	//		}
	//	}
	//}

	return result;
}

//--------------------------------------------------------------------------
int	COverlay::getVehicleIndex(CVehicle *vehicle)
{
	int result = 0;

	for (int i = 0; i < gSit->vehicleCount; i++)
	{
		CVehicle *sitVehicle = &gSit->vehicleList[i];

		if (sitVehicle == vehicle)
		{
			result = i;
			break;
		}
	}

	return result;
}

//--------------------------------------------------------------------------
float	COverlay::getFadePercent(float timer, float wait, float fadeTime)
{
	assert(fadeTime > 0.0F);

	float result = 1.0F;

	if (timer > wait - fadeTime)
	{
		result = (wait - timer) / fadeTime;
	}
	else if (timer < fadeTime)
	{
		result = timer / fadeTime;
	}

	if (result > 1.0F) { result = 1.0F; }
	if (result < 0.0F) { result = 0.0F; }

	return result;
}

//--------------------------------------------------------------------------
float	COverlay::getDifferenceInLapTime(CVehicle *vehicle)
{
	float result       = 0.0F;
	float previousBest = 0.0F;
	int   fastIndex    = vehicleList[0].fastLapIndex;

	for (int i = 0; i < vehicle->ap.nextcheckpoint; i++)
	{
		previousBest += vehicle->ap.time2checkpoint[fastIndex][i];
	}

	float current = vehicle->getCurrentSectorTime();

	result = previousBest - current;

	return result;
}

static SD3DTLVertex bars[4] =
{
	{ 0,0,2,0.5,0x80000000,0,0.5,0.5 },
	{ 0,0,2,0.5,0x80000000,0,0.5,0.5 },
	{ 0,0,2,0.5,0x80000000,0,0.5,0.5 },
	{ 0,0,2,0.5,0x80000000,0,0.5,0.5 }
};

static unsigned short	barFaces[6] = { 0,1,2,0,2,3 };

//--------------------------------------------------------------------------
void	COverlay::drawShade(int x1, int y1, int x2, int y2, int color, float dist)
{
	if (dist <= 0.0F)
	{
		dist = g3D->getNext2DZ();
	}

	float w = 1.0f / dist;

	bars[0].x = (float)x1;
	bars[0].y = (float)y1;
	bars[0].z = dist;
	bars[0].w = w;
	bars[1].x = (float)x2;
	bars[1].y = (float)y1;
	bars[1].z = dist;
	bars[1].w = w;
	bars[2].x = (float)x2;
	bars[2].y = (float)y2;
	bars[2].z = dist;
	bars[2].w = w;
	bars[3].x = (float)x1;
	bars[3].y = (float)y2;
	bars[3].z = dist;
	bars[3].w = w;

//	int opacity = int(percent * 255.0F * 0.7F);
//	int shade   = (opacity << 24) | (r << 16) | (g << 8) | b;

	bars[0].bgra = color;
	bars[1].bgra = color;
	bars[2].bgra = color;
	bars[3].bgra = color;

	//float	x,y,z,w;		// 2D view coordinates
	//unsigned int	bgra;		// Color + alpha
	//unsigned int	spec;		// Specular + fog
	//float	u,v;			// UV coordinates (0..1)

	//bars[0].

	memcpy(g3D->getTempVertexBuffer(),bars,sizeof(bars));

	g3D->texture(&whiteTexture);
	g3D->setPolyType(0);
	if (bars[0].bgra > 0xfeffffff) {
		g3D->disableBlend();
	} else {
		g3D->enableBlend();
	}
	g3D->polyList((SD3DTLVertex*)g3D->getTempVertexBuffer(), 4, barFaces, 2);
	g3D->disableBlend();
	g3D->setPolyType(POLY_ZBUFFER);
}


//--------------------------------------------------------------------------
void	COverlay::drawShadeFromTop(int size, int color)
{
	assert(size < PIXY - 1);

	drawShade(0, 0, PIXX - 1, size, color);
}

//--------------------------------------------------------------------------
void	COverlay::drawShadeFromBottom(int size, int color)
{
	assert(size < PIXY - 1);

	drawShade(0, PIXY - 1 - size, PIXX - 1, PIXY - 1, color);
}

//--------------------------------------------------------------------------
void	COverlay::drawGridPositions()
{
	if (PIXX < 640) { return; }

	float fadePercent = getFadePercent(raceInformationTimer, raceInformationWait, 0.5);

	char text[256];

	int i;
	int characterWidth  = gSmallLCDFont->getCharWidth('0') + 2;
	int characterHeight = gSmallLCDFont->getCharHeight('0') + 2;
	int column1         = columnOffset + 32;
	int column2         = column1 + 140;
	int column3         = column2 + 140;
	int column4         = column3 + 140;
	int labelCount      = 8;

	int count = gSit->vehicleCount;
	if (count < 8) { count = 8; }

	if (count > 5)
	{
		labelCount = 8;
	}

	int shadeHeight = characterHeight * ((labelCount >= 4) ? 4 : 3) + characterHeight * 0.5;
	int startY      = PIXY - 1 - shadeHeight;
	int y           = startY + characterHeight;

	drawShadeFromBottom(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));

	y = startY + characterHeight / 2;

	setColorYellow();
	drawText("Starting Grid", column1, y, fadePercent);

	for (i = 0; i < count; i++)
	{
		int index = i;

		if (index >= gSit->vehicleCount) { index = gSit->vehicleCount - 1; }

		int columnA;
		int columnB;

		if (i <= 1)
		{
			columnA = column1;
			columnB = columnA + characterWidth * 2;
		}
		else if (i <= 3)
		{
			columnA = column2;
			columnB = columnA + characterWidth * 2;
		}
		else if (i <= 5)
		{
			columnA = column3;
			columnB = columnA + characterWidth * 2;
		}
		else if (i <= 7)
		{
			columnA = column4;
			columnB = columnA + characterWidth * 2;
		}

		if (i % 2 == 1)
		{
			y  = startY + characterHeight;
			y += characterHeight * 2;
		}
		else
		{
			y  = startY + characterHeight;
			y += characterHeight * 1;
		}

		sprintf(text, "%d", i + 1);
		setColorYellow();
		drawText(text, columnA, y, fadePercent);
		setColorWhite();
		drawText(gSit->vehicleList[index].driverName, columnB, y, fadePercent);
	}
}

////--------------------------------------------------------------------------
//void	COverlay::drawTrackInformation()
//{
//	if (PIXX < 640) { return; }
//
//	float fadePercent = getFadePercent(raceInformationTimer, raceInformationWait, 0.5);
//
//	char text[256];
//
//	#ifdef WINCE
//	int shadeHeight  = characterHeight * 4.5F;
//	int labelY       = float(characterHeight) * 1.5F;
//	#else
//	int shadeHeight  = characterHeight * 3.5F;
//	int labelY       = characterHeight / 2;
//	#endif
//	int informationY = labelY + characterHeight * 1.5F;
//
//	int column1 = columnOffset + 32;
//	int column2 = column1 + 160;
//	int column3 = column2 + 80;
//	int column4 = column3 + 120;
//	int column5 = column4 + 100;
//
//	// Draw the shaded background
//
//	drawShadeFromTop(shadeHeight, MAKE_ARGB(fadePercent * 255, 0, 0, 0));
//
//	// Draw the race track
//
//	setColorYellow();
//	drawText("Track", column1, labelY, fadePercent);
//	setColorWhite();
//	drawText(gRace->trackList[gRace->getCurTrack()].descr, column1, informationY, fadePercent);
//
//	// Draw the lap count
//
//	if (isRaceModeTimerBased(raceModeFlag)) {
//		setColorYellow();
//		drawText(Message("Laps"), column2, labelY, fadePercent);
//		sprintf(text, "%d", numberOfLaps);
//		setColorWhite();
//		drawText(text, column2, informationY, fadePercent);
//	} else {
//		setColorYellow();
//		drawText(Message("Time"), column2, labelY, fadePercent);
//		sprintf(text, Message("%d minutes"), numberOfLaps);
//		setColorWhite();
//		drawText(text, column2, informationY, fadePercent);
//	}
//
//	// Draw the course distance
//
//	if (!isRaceModeScoreBased(raceModeFlag)) {
//		setColorYellow();
//		drawText(Message("Distance"), column3, labelY, fadePercent);
//		sprintf(text, "%.2f miles", trackDistance / 5284.0F);
//		setColorWhite();
//		drawText(text, column3, informationY, fadePercent);
//	}
//
//	// Draw the time of day
//
//	setColorYellow();
//	drawText("Time", column4, labelY, fadePercent);
//	setColorWhite();
//	drawText(getTimeName(gWeather->getTime()), column4, informationY, fadePercent);
//
//	// Draw the weather conditions
//
//	setColorYellow();
//	drawText("Weather", column5, labelY, fadePercent);
//	setColorWhite();
//	drawText(getWeatherName(gWeather->getWeather()), column5, informationY, fadePercent);
//}

//--------------------------------------------------------------------------
CVehicle *	COverlay::getPlayer(int index) const
{
	CVehicle *result = NULL;

	for (int i = 0; i < gSit->vehicleCount; i++)
	{
		if (gSit->vehicleList[i].localPlayerIndex == index)
		{
			result = &gSit->vehicleList[i];
			break;
		}
	}

	return result;
}

//--------------------------------------------------------------------------
CVehicle *	COverlay::getPlayerOne() const
{
	return getPlayer(0);
}

//--------------------------------------------------------------------------
CVehicle *	COverlay::getPlayerTwo() const
{
	return getPlayer(1);
}

//--------------------------------------------------------------------------
void	COverlay::drawRaceOverallResults()
{
	int i, j;
	int x = 32;
	int y = 32;

	setColorRed();
	drawText(Message("Overall Race Results"), x, y);

	y += characterHeight * 1.5F;

	char text[256];
	char text2[256];

	int column1 = x;		// Place
	int column2 = column1 + 60;	// Driver
	int column3 = column2 + 120;	// Laps complete
	int column4 = column3 + 60;	// Total time
	int column5 = column4 + 120;	// Fast lap
	int column6 = column5 + 120;	// Average lap
	int column7 = column6 + 100;
	int column8 = 0;
	int column9 = 0;

	// Draw the categories

	setColorYellow();
	drawText(Message("Place"), column1, y);
	drawText(Message("Driver"), column2, y);

	if (isRaceModeScoreBased(raceModeFlag)) {
		drawText(Message("Score"), column3, y);
	} else {
		drawText(Message("Laps"), column3, y);
		drawText(Message("Total Time"), column4, y);
		drawText(Message("Fast Lap"), column5, y);
		if (gRace->teamCount > 0) {
			drawText(Message("Points"), column6, y);
		} else {
			drawText(Message("Avg Lap"), column6, y);
		}
	}

	y += characterHeight;

	setColorWhite();

	int curPlace = 1;

	for (i = 0; i < gRace->driverCount; i++)
	{
		for (j = 0; j < gRace->driverCount; j++)
		{
			SDriver *d = &gRace->driverList[j];

			if (d->place == curPlace)
			{
				if (gRace->teamCount > 0) {
					int colorArray[2] = { STATIC_RED, STATIC_BLU };
					solidBox(0, y, PIXX-1, y+characterHeight, colorArray[d->team]);
				}

				// Place

				sprintf(text, "%d", d->place);
				drawText(text, column1, y);

				// Driver

				drawText(d->name, column2, y);

				if (isRaceModeScoreBased(raceModeFlag)) {

					// Score

					sprintf(text, "%d", (int)d->score);
					drawText(text, column3, y);

				} else {

					// Laps Complete

					sprintf(text, "%d", d->laps);
					drawText(text, column3, y);

					// Total Time

					getTimeString2(d->raceTime, text);
					drawText(text, column4, y);

					// Fast Lap

					getTimeString2(d->fastLap, text);
					drawText(text, column5, y);

					// Points of average Lap

					if (gRace->teamCount > 0) {
						sprintf(text, "%d", d->points);
					} else {
						getTimeString2(d->averageLapTime, text);
					}
					drawText(text, column6, y);
				}

				y += characterHeight;
				curPlace++;
				break;
			}
		}
	}

	y = characterHeight * 13;

	// Draw the multiplayer session results.

	column1 = x;			// Driver
	column2 = column1 + 180;	// 1st
	column3 = column2 + 180;	// 2nd
	column4 = column3 + 50;		// 3rd
	column5 = column4 + 50;		// 4th
	column6 = column5 + 50;		// 5th
	column7 = column6 + 50;		// 6th
	column8 = column7 + 50;		// 7th
	column9 = column8 + 50;		// 8th

	// Draw team results

	if (gRace->teamCount > 0) {

		setColorRed();
		drawText(Message("Team results"), x, y);
		y += characterHeight * 1.5F;

		setColorYellow();
		drawText(Message("Team"), column1, y);
		if (isRaceModeScoreBased(raceModeFlag)) {
			drawText(Message("Total score"), column2, y);
		} else {
			drawText(Message("Total points"), column2, y);
		}
		y += characterHeight;

		setColorWhite();
		for (i = 0 ; i < gRace->teamCount ; ++i) {
			drawText(getNetTeamName(i), column1, y);
			sprintf(text, "%d", (int)gRace->teamList[i].score);
			drawText(text, column2, y);
			y += characterHeight;
		}

		y += characterHeight;
	}

	setColorRed();
	drawText("Individual Best Results", x, y);

	y += characterHeight * 1.5F;

	// Draw the categories

	setColorYellow();
	drawText("Statistics", column1, y);
	drawText("Driver", column2, y);
	drawText("Value", column3, y);

	#ifndef WINCE
	//drawText("5th", column6, y);
	//drawText("6th", column7, y);
	//drawText("7th", column8, y);
	//drawText("8th", column9, y);
	#endif // WINCE

	setColorWhite();

	float value;

	// Fast Lap

	if (!isRaceModeScoreBased(raceModeFlag)) {
		y += characterHeight;
		setColorWhite();
		drawText(Message("Fast Lap Time"), column1, y);
		getBestFastLapTime(text, value);
		setColorWhite();
		drawText(text, column2, y);
		getTimeString3(value, text2);
		sprintf(text, Message("%s seconds"), text2);
		drawText(text, column3, y);
	}

	// Average Lap

	if (!isRaceModeScoreBased(raceModeFlag)) {
		y += characterHeight;
		setColorWhite();
		drawText(Message("Average Lap Time"), column1, y);
		getBestAverageLapTime(text, value);
		setColorWhite();
		drawText(text, column2, y);
		getTimeString3(value, text2);
		sprintf(text, Message("%s seconds"), text2);
		drawText(text, column3, y);
	}

	// Hang Time

	y += characterHeight;
	setColorWhite();
	drawText(Message("Longest Hang Time"), column1, y);
	getBestLongestHangTime(text, value);
	setColorWhite();
	drawText(text, column2, y);
	getTimeString3(value, text2);
	sprintf(text, Message("%s seconds"), text2);
	drawText(text, column3, y);

	// Longest Jump

	y += characterHeight;
	setColorWhite();
	drawText(Message("Longest Jump"), column1, y);
	getBestLongestJump(text, value);
	setColorWhite();
	drawText(text, column2, y);
	sprintf(text, Message("%.3f feet"), value);
	drawText(text, column3, y);

	// Top Speed

	y += characterHeight;
	setColorWhite();
	drawText(Message("Top Speed"), column1, y);
	getBestTopSpeed(text, value);
	setColorWhite();
	drawText(text, column2, y);
	sprintf(text, Message("%.3f mph"), FPS2MPH(value));
	drawText(text, column3, y);

	// Average Speed

	y += characterHeight;
	setColorWhite();
	drawText(Message("Average Speed"), column1, y);
	getBestAverageSpeed(text, value);
	setColorWhite();
	drawText(text, column2, y);
	sprintf(text, Message("%.3f mph"), FPS2MPH(value));
	drawText(text, column3, y);

	y += characterHeight;
	y += characterHeight;
	setColorWhite();
	sprintf(text, Message("Press %s to continue..."), gBaseUI->getCancelButtonName());
	drawText(text, column1, y);
}

//--------------------------------------------------------------------------
void	COverlay::drawRaceGraph()
{
}

//--------------------------------------------------------------------------
void	COverlay::drawRaceIndividualBests()
{
	int i;
	int x = 32;
	int y = 32;

	setColorRed();
	drawText(Message("Individual Bests"), x, y);

	char text[256];

	int column1 = x;		// Statistic
	int column2 = column1 + 170;	// Driver
	int column3 = column2 + 170;	// Value

	// Draw the categories

	y += characterHeight * 1.5F;
	setColorYellow();
	drawText(Message("Statistic"), column1, y);
	drawText(Message("Driver"), column2, y);
	drawText(Message("Value"), column3, y);

//	CDriverStatisticsData *stats = NULL;
//
//	// Total time
//
//	y += characterHeight * 1.5;
//	setColorWhite();
//	stats = gDriverStatistics->getBestTotalTime();
//	drawText(Message("Total Time"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	getTimeString2(stats->getTotalLapTime(), text);
//	drawText(text, column3, y);
//
//	// Fast Lap
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestFastLap();
//	drawText(Message("Fast Lap"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	getTimeString2(stats->getTotalLapTime(), text);
//	drawText(text, column3, y);
//
//	// Average Lap
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestAverageLap();
//	drawText(Message("Average Lap"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	getTimeString2(stats->getTotalLapTime(), text);
//	drawText(text, column3, y);
//
//	// Hang Time
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestHangTime();
//	drawText(Message("Longest Hang Time"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	getTimeString3(stats->getTotalLapTime(), text);
//	drawText(text, column3, y);
//
//	// Longest Jump
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestLongestJump();
//	drawText(Message("Longest Jump"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	sprintf(text, "%.2f", stats->getLongestJump());
//	drawText(text, column3, y);
//
//	// Mileage
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestMileage();
//	drawText(Message("Mileage"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	sprintf(text, "%.2f", stats->getOdometer() / 5280.0);
//	drawText(text, column3, y);
//
//	// Throttle Time
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestMileage();
//	drawText("Full Throttle", column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	float totalTime = stats->getTotalLapTime();
//	float throttlePercent = 0;
//
//	if (totalTime > 0)
//	{
//		throttlePercent = stats->getFullThrottleTime() / totalTime;
//	}
//
//	sprintf(text, "%.2f%%", throttlePercent * 100.0);
//	drawText(text, column3, y);
//
//	// Brake Time
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestMileage();
//	drawText(Message("Full Brake"), column1, y);
//	drawText(stats->getDriverName(), column2, y);
//	float brakePercent = 0;
//
//	if (totalTime > 0)
//	{
//		brakePercent = stats->getFullBrakeTime() / totalTime;
//	}
//
//	sprintf(text, "%.2f%%", brakePercent * 100.0);
//	drawText(text, column3, y);
}

//--------------------------------------------------------------------------
void	COverlay::drawRaceResults(CVehicle *vehicle)
{
	vehicle = &gSit->vehicleList[0];
//	CDriverStatisticsData *stats = gDriverStatistics->getStatistics(*vehicle);
//
//	int i;
//	int x = 32;
//	int y = 32;
//
//	char text[256];
//	char text2[256];
//
//	setColorRed();
//	drawText(Message("Place Results"), x, y);
//
//	int column1 = x;		// Statistic
//	int column2 = column1 + 170;	// Driver
//	int column3 = column2 + 170;	// Value
//
//	// Driver Name
//
//	y += characterHeight * 1.5;
//	setColorYellow();
//	drawText(Message("Driver"), column1, y);
//	setColorWhite();
//	drawText(stats->getDriverName(), column2, y);
//
//	// Truck Name
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Truck"), column1, y);
//	setColorWhite();
//	drawText(vehicle->truckName, column2, y);
//
//	// Total time
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Total Time"), column1, y);
//	getTimeString2(stats->getTotalLapTime(), text);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Fast Lap
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Fast Lap"), column1, y);
//	getTimeString2(stats->getFastestLapTime(), text);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Average Lap
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Average Lap"), column1, y);
//	getTimeString2(stats->getAverageLapTime(), text);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Hang Time
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Longest Hang Time"), column1, y);
//	getTimeString3(stats->getLongestHangTime(), text2);
//	sprintf(text, Message("%s seconds"), text2);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Longest Jump
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Longest Jump"), column1, y);
//	sprintf(text, Message("%.2f feet"), stats->getLongestJump());
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Mileage
//
//	y += characterHeight;
//	setColorYellow();
//	drawText(Message("Mileage"), column1, y);
//	sprintf(text, Message("%.2f miles"), stats->getOdometer() / 5280.0);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Throttle Time
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestMileage();
//	setColorYellow();
//	drawText(Message("Full Throttle"), column1, y);
//	float totalTime = stats->getTotalLapTime();
//	float throttlePercent = 0;
//
//	if (totalTime > 0)
//	{
//		throttlePercent = stats->getFullThrottleTime() / totalTime;
//	}
//
//	sprintf(text, "%.2f%%", throttlePercent * 100.0);
//	setColorWhite();
//	drawText(text, column2, y);
//
//	// Brake Time
//
//	y += characterHeight;
//	setColorWhite();
//	stats = gDriverStatistics->getBestMileage();
//	setColorYellow();
//	drawText(Message("Full Brake"), column1, y);
//	float brakePercent = 0;
//
//	if (totalTime > 0)
//	{
//		brakePercent = stats->getFullBrakeTime() / totalTime;
//	}
//
//	sprintf(text, "%.2f%%", brakePercent * 100.0);
//	setColorWhite();
//	drawText(text, column2, y);
}

//--------------------------------------------------------------------------
void	COverlay::getBestTotalLapTime(char *name, float &value) const
{
	value = 0.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].raceTime;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && ((value == 0.0f) || (value > current)) && (current != 0.0f))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestFastLapTime(char *name, float &value) const
{
	value = 0;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].fastLap;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && ((value == 0) || (value > current)) && (current != 0.0f))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestAverageLapTime(char *name, float &value) const
{
	value = 0;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].averageLapTime;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && (value == 0) || (value > current) && (current != 0.0f))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestLongestHangTime(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].longestHangTime;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && (value < current))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestLongestJump(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].longestJump;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && (value < current))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestTopSpeed(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].topSpeed;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && (value < current))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestAverageSpeed(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].averageSpeed;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && (value < current))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestFullBrakePercent(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].fullBrakePercent;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && ((value == -1.0f) || (value < current)))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestFullThrottlePercent(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].fullThrottlePercent;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && ((value == -1.0f) || (value > current)))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::getBestShortestLapDistance(char *name, float &value) const
{
	value = -1.0f;

	strcpy(name, Message("DNF"));

	for (int i = 0; i < gRace->driverCount; i++)
	{
		float current  = gRace->driverList[i].shortestLapDistance;
		int   finished = gSit->vehicleList[i].finishedRace;

		if (finished && ((value == -1.0f) || (value < current)))
		{
			value = current;
			strcpy(name, gRace->driverList[i].name);
		}
	}
}

//--------------------------------------------------------------------------
void	COverlay::drawReplay()
{
	//int i, j;
	//
	//// Driver, place, fast lap, topspeed
	//
	//char text[256];
	//char text2[256];
	//char text3[256];
	//
	//int characterHeight = gOverlay->characterHeight;
	//#ifdef WINCE
	//int shadeHeight     = characterHeight * 4;
	//#else
	//int shadeHeight     = characterHeight * 3;
	//#endif
	//int startY          = PIXY - 1 - shadeHeight;
	//int row1            = startY + characterHeight / 2;
	//int row2            = row1 + characterHeight;
	//
	//int column1 = gOverlay->columnOffset + 32;
	//int column2 = column1 + 250;
	//int column3 = gOverlay->columnOffset + 640 - 90;
	//
	//// Draw the shaded background
	//
	//gOverlay->drawShadeFromBottom(shadeHeight);
	//
	//// Draw the race track
	//
	//gOverlay->setColorWhite();
	//gOverlay->drawText(vehicleData->vehicle->driverName, column1, row1);
	//gOverlay->setColorAqua();
	//gOverlay->drawText(vehicleData->vehicle->truckName, column1, row2);
	//
	////// Draw the lap count
	////
	////setColorYellow();
	////drawText(Message("Position"), column2, labelY, fadePercent);
	////sprintf(text, "%d", data->getPlace());
	////setColorWhite();
	////drawText(text, column2, informationY, fadePercent);
	//
	//int newFastLap   = 0;
	//
	//if (vehicleData->fastLapIndex == vehicleData->vehicle->getLapsFinished() - 1)
	//{
	//	newFastLap = 1;
	//}
	//
	//// Draw the current lap
	//
	//gOverlay->setColorYellow();
	//gOverlay->drawTextC(Message("LAP"), column2, row1);
	//sprintf(text, "%d", vehicleData->vehicle->getLapsFinished());
	//gOverlay->setColorWhite();
	//gOverlay->drawTextC(text, column2, row2);
	//
	//// Draw the lap time
	//
	//if (newFastLap)
	//{
	//	gOverlay->setColorRed();
	//	gOverlay->drawTextR(Message("NEW FAST LAP TIME"), column3, row1);
	//}
	//else
	//{
	//	gOverlay->setColorYellow();
	//	gOverlay->drawTextR(Message("LAP TIME"), column3, row1);
	//}
	//
	//// Get the difference in time from this lap and the fastest lap they have run yet
	//
	//float difference = vehicleData->vehicle->getLastLapTime() - vehicleData->vehicle->getFastLapTime();
	//
	//gOverlay->setColorWhite();
	//gOverlay->getTimeString2(vehicleData->vehicle->getLastLapTime(), text2);
	//
	//if (difference != 0)
	//{
	//	gOverlay->getTimeString2(difference, text3, 1);
	//	sprintf(text, "%s (%s)", text2, text3);
	//}
	//else
	//{
	//	sprintf(text, "%s", text2);
	//}
	//
	//gOverlay->drawTextR(text, column3, row2);
	//
	////// Draw the top speed
	////
	////setColorYellow();
	////drawText(Message("Top Speed"), column5, labelY);
	////setColorWhite();
	////sprintf(text, Message("%.2f MPH"), FPS2MPH(data->getTopSpeed()));
	////drawText(text, column5, informationY);
}
